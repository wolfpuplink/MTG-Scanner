package com.mtgscanner.app

import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.camera.core.CameraInfo
import androidx.camera.view.LifecycleCameraController
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.scan.CameraTurn
import com.mtgscanner.app.scan.ParsedCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Frames are read on the camera's thread, where most of CameraX can't be used. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class AutoScanTest {
    private val app = ApplicationProvider.getApplicationContext<MtgApp>()

    private fun <T> onCameraThread(block: () -> T): T {
        val thread = Executors.newSingleThreadExecutor()
        try { return thread.submit(Callable { block() }).get() } finally { thread.shutdown() }
    }

    /** A camera whose sensor is mounted at 90°, as on nearly every phone. */
    private val camera = Proxy.newProxyInstance(CameraInfo::class.java.classLoader, arrayOf(CameraInfo::class.java)) { _, method, args ->
        check(method.name == "getSensorRotationDegrees")
        (90 - (args?.first() as Int) * 90).mod(360)
    } as CameraInfo

    @Test fun `the turn can be worked out on the camera's thread`() {
        val controller = LifecycleCameraController(app)
        val refused = runCatching { onCameraThread { controller.cameraInfo } }.exceptionOrNull()
        assertTrue("asking directly is refused, which is what stopped auto scan", (refused as? ExecutionException)?.cause is IllegalStateException)

        val turn = CameraTurn { controller.cameraInfo }
        assertEquals(0, onCameraThread { turn.of(Surface.ROTATION_0, 90) })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("still fine before the camera has started", 0, onCameraThread { turn.of(Surface.ROTATION_0, 90) })
    }

    @Test fun `the camera is asked for once, on the main thread, and then used`() {
        val askedOnMain = mutableListOf<Boolean>()
        val answers = ArrayDeque(listOf(null, camera))
        val turn = CameraTurn { askedOnMain += Looper.myLooper() == Looper.getMainLooper(); answers.removeFirst() }
        repeat(3) {
            onCameraThread { turn.of(Surface.ROTATION_0, 90) }
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals("asked again only while there's no camera", listOf(true, true), askedOnMain)
        assertEquals("held as the screen is", 0, onCameraThread { turn.of(Surface.ROTATION_0, 90) })
        assertEquals("the screen stayed upright but the phone was turned", 90, onCameraThread { turn.of(Surface.ROTATION_0, 0) })
        assertEquals("a tablet on its side", 0, onCameraThread { turn.of(Surface.ROTATION_90, 0) })
    }

    @Test fun `two frames of a card are enough to look it up`() {
        SystemClock.setCurrentTimeMillis(10_000)
        startMlKit(app)
        val vm = ScannerViewModel(app)
        val frame = ParsedCard(listOf("Llanowar Elves"), listOf("168/269 C", "DOM • EN"))
        onCameraThread { vm.onFrame(frame) }
        assertEquals(UiState.Idle, vm.state.value)
        onCameraThread { vm.onFrame(frame) }
        assertEquals("without touching the button", UiState.Working, vm.state.value)
    }

    // ---------- How soon a card is settled ----------

    private fun version(name: String, set: String, number: String) = com.mtgscanner.app.data.parsePrinting(
        org.json.JSONObject().put("id", "$set-$number").put("name", name).put("set", set).put("set_name", set).put("collector_number", number)
            .put("rarity", "common").put("released_at", "2020-01-01").put("finishes", org.json.JSONArray(listOf("nonfoil"))),
    )

    private class Cards(val versions: List<com.mtgscanner.app.data.Printing>, val fails: Boolean = false) : com.mtgscanner.app.data.CardLookup {
        val asked = mutableListOf<String>()
        override suspend fun named(fuzzyName: String, setCode: String?) =
            versions.firstOrNull()?.card.also { asked += "name"; if (fails) throw java.io.IOException("No connection") }
        override suspend fun printings(name: String) = versions.also { asked += "versions" }
        override suspend fun bySetAndNumber(setCode: String, collectorNumber: String) = null.also { asked += "number" }
    }

    private fun scanning(cards: Cards): ScannerViewModel {
        SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + 10_000)
        startMlKit(app)
        return ScannerViewModel(app).apply { scanner = com.mtgscanner.app.scan.CardScanner(cards) }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(500) { shadowOf(Looper.getMainLooper()).idle(); if (condition()) return; Thread.sleep(10) }
        throw AssertionError(what)
    }

    private fun tick() = SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + 300)

    /** Shows frames until the card is settled, and says how many that took. */
    private fun ScannerViewModel.show(vararg info: String, name: String = "Bear"): Int {
        repeat(9) {
            tick()
            onFrame(ParsedCard(listOf(name), info.toList()))
            if (state.value != UiState.Idle && state.value !is UiState.Added) return it + 1
            if (it > 0) shadowOf(Looper.getMainLooper()).idle()
        }
        throw AssertionError("never settled")
    }

    private fun ScannerViewModel.added(): UiState.Added {
        waitUntil("the card wasn't added: ${state.value}") { state.value is UiState.Added }
        return state.value as UiState.Added
    }

    @Test fun `a card with one version doesn't need its small print`() {
        val cards = Cards(listOf(version("Bear", "aaa", "7")))
        val vm = scanning(cards)
        assertEquals("two that agree on the name will do", 2, vm.show())
        assertEquals("aaa-7" to true, vm.added().let { it.card.id to it.sure })
        assertEquals(listOf("name", "versions"), cards.asked)
    }

    @Test fun `reading goes on until one version stands out`() {
        val versions = listOf(version("Bear", "aaa", "7"), version("Bear", "bbb", "9"), version("Bear", "bbb", "200"))
        val set = scanning(Cards(versions))
        assertEquals("only one is from this set", 2, set.show("AAA"))
        assertEquals("aaa-7", set.added().card.id)

        val doubt = scanning(Cards(versions))
        assertEquals("two are, so it looks as long as before", 5, doubt.show("BBB"))
        assertEquals(false, doubt.added().sure)

        val number = scanning(Cards(versions))
        assertEquals("a number alone could be a misread 9/9", 5, number.show("9"))
        assertEquals("bbb-9", number.added().card.id)
    }

    @Test fun `the versions already found save asking for the number`() {
        val cards = Cards(listOf(version("Bear", "bbb", "9"), version("Bear", "bbb", "200")))
        val vm = scanning(cards)
        repeat(2) { vm.onFrame(ParsedCard(listOf("Bear"), emptyList())) }
        waitUntil("not found early") { cards.asked.size == 2 }
        vm.onFrame(ParsedCard(listOf("Bear"), listOf("200/250 C", "BBB • EN")))
        assertEquals(UiState.Working, vm.state.value)
        assertEquals("bbb-200" to true, vm.added().let { it.card.id to it.sure })
        assertEquals(listOf("name", "versions"), cards.asked)
    }

    @Test fun `a slow phone settles by time`() {
        val vm = scanning(Cards(listOf(version("Bear", "bbb", "9"), version("Bear", "bbb", "200"))))
        repeat(3) {
            assertEquals(UiState.Idle, vm.state.value)
            vm.onFrame(ParsedCard(listOf("Bear"), emptyList()))
            SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + 800)
        }
        assertEquals(UiState.Working, vm.state.value)
    }

    @Test fun `the same card counts again only after it's gone for a second`() {
        val vm = scanning(Cards(listOf(version("Bear", "aaa", "7"))))
        fun later(ms: Long) = SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + ms)
        fun nothing() = vm.onFrame(ParsedCard(emptyList(), emptyList()))
        vm.show(); val first = vm.added()
        later(5_000)
        repeat(6) { vm.onFrame(ParsedCard(listOf("Bear"), emptyList())) }
        nothing(); later(900); nothing()
        repeat(6) { vm.onFrame(ParsedCard(listOf("Bear"), emptyList())) }
        assertTrue("a flicker doesn't count it twice", vm.state.value === first)
        nothing(); later(1_000); nothing()
        assertTrue(vm.show() <= 3)
        waitUntil("not scanned again") { vm.state.value is UiState.Added && vm.state.value !== first }
    }

    @Test fun `losing the connection is still reported`() {
        val vm = scanning(Cards(emptyList(), fails = true))
        assertEquals(5, vm.show())
        waitUntil("no error shown") { vm.state.value is UiState.Error }
    }

    @Test fun `one misread name doesn't start it over, but another card does`() {
        val vm = scanning(Cards(listOf(version("Bear", "bbb", "9"), version("Bear", "bbb", "200"))))
        fun frame(name: String) { tick(); vm.onFrame(ParsedCard(listOf(name), emptyList())) }
        repeat(4) { frame("Bear") }
        frame("Qxzvw kjh")
        assertEquals(UiState.Idle, vm.state.value)
        frame("Bear")
        assertEquals("the fifth to agree", UiState.Working, vm.state.value)

        val swapped = scanning(Cards(listOf(version("Oxen", "bbb", "9"), version("Oxen", "bbb", "200"))))
        repeat(4) { tick(); swapped.onFrame(ParsedCard(listOf("Bear"), listOf("AAA • EN"))) }
        repeat(5) { tick(); swapped.onFrame(ParsedCard(listOf("Oxen"), emptyList())) }
        assertEquals("counted from the second Oxen", UiState.Idle, swapped.state.value)
        tick(); swapped.onFrame(ParsedCard(listOf("Oxen"), emptyList()))
        assertEquals(UiState.Working, swapped.state.value)
    }

    @Test fun `the card is cut out the same as by turning the whole picture first`() {
        val w = 40; val h = 30
        val picture = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        for (x in 0 until w) for (y in 0 until h) picture.setPixel(x, y, android.graphics.Color.rgb(x * 6, y * 8, 99))
        fun turned(b: android.graphics.Bitmap, r: android.graphics.Rect, by: Int) = android.graphics.Bitmap.createBitmap(
            b, r.left, r.top, r.width(), r.height(), android.graphics.Matrix().apply { postRotate(by.toFloat()) }, true,
        )
        for (by in listOf(0, 90, 180, 270)) {
            val whole = turned(picture, android.graphics.Rect(0, 0, w, h), by)
            val part = android.graphics.Rect(4, 7, 17, 26)
            val expected = android.graphics.Bitmap.createBitmap(whole, part.left, part.top, part.width(), part.height())
            val got = turned(picture, com.mtgscanner.app.scan.beforeTurn(part, by, w, h), by)
            assertEquals("$by°", expected.width to expected.height, got.width to got.height)
            for (x in 0 until got.width) for (y in 0 until got.height) assertEquals("$by° at $x,$y", expected.getPixel(x, y), got.getPixel(x, y))
        }
    }

    @Test fun `times are shown only when asked for`() {
        val vm = scanning(Cards(listOf(version("Bear", "aaa", "7"))))
        vm.show(); vm.added()
        assertEquals(null, vm.times.value)
        ScanTimes.show(app, true)
        val timed = scanning(Cards(listOf(version("Bear", "aaa", "7"))))
        timed.show(); timed.added()
        assertTrue(timed.times.value!!, timed.times.value!!.contains("2 pictures"))
        assertEquals("1.8s in all · 3 pictures, 0.4s each (1920×1440) · lookup 0.5s · saving 0.1s", ScanTimes.describe(1800, 3, 400, "1920×1440", 500, 60))
    }

    @Test fun `a quick phone reads for longer than five pictures`() {
        val vm = scanning(Cards(listOf(version("Bear", "bbb", "9"), version("Bear", "bbb", "200"))))
        fun frame() { SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + 150); vm.onFrame(ParsedCard(listOf("Bear"), emptyList())) }
        repeat(8) { frame() }
        assertEquals(UiState.Idle, vm.state.value)
        frame()
        assertEquals(UiState.Working, vm.state.value)
    }

    @Test fun `pictures are as sharp as can be without being huge`() {
        fun size(w: Int, h: Int) = android.util.Size(w, h)
        val galaxy = listOf(size(4000, 3000), size(1440, 1080), size(1920, 1080), size(1440, 1440), size(640, 480))
        assertEquals(size(1920, 1080), com.mtgscanner.app.ui.sharpEnough(galaxy).first())
        assertEquals("nothing else to choose", listOf(size(4000, 3000)), com.mtgscanner.app.ui.sharpEnough(listOf(size(4000, 3000))))
    }

    @Test fun `a scan is saved while prices are still coming in`() = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val repo = app.repository
        fun price(id: Int, trend: Double) = com.mtgscanner.app.data.CardmarketPrice(id, null, trend, null, null, null, null)
        fun card(id: Int) = version("Bear", "aaa", "$id").card.copy(cardmarketId = id)
        repo.importPrices(sequenceOf(price(1, 1.0), price(99_999, 5.0)))
        repo.recordScan(card(1))
        val saved = java.util.concurrent.CompletableFuture<String?>()
        repo.importPrices(sequence {
            for (id in 1..5_000) {
                // Halfway through, someone scans a card. Before, this waited for the import, and so for ever here.
                if (id == 2_500) java.util.concurrent.Executors.newSingleThreadExecutor().submit {
                    kotlinx.coroutines.runBlocking { saved.complete(repo.recordScan(card(2)).priceEur) }
                }.get(10, java.util.concurrent.TimeUnit.SECONDS)
                yield(price(id, 2.0))
            }
        })
        assertEquals("with the price that had arrived", "2.00", saved.get())
        assertEquals("known cards are repriced", "2.00", repo.recordScan(card(1)).priceEur)
        assertEquals("a price that's no longer listed goes", null, repo.recordScan(card(99_999)).priceEur)
    }

    @Test fun `a big box doesn't hold up its list`() = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val repo = app.repository
        val cards = (1..3_000).map { version("Card $it", "aaa", "$it").card.copy(priceEur = "1.00") }
        val box = repo.createFolder("Big")
        repo.importCollection(cards.map { com.mtgscanner.app.data.ImportCard(it, 1, false, false) }, box)
        val start = System.nanoTime()
        val summary = repo.folders.first().single { it.id == box }
        val took = (System.nanoTime() - start) / 1_000_000
        assertEquals(3_000, summary.cardCount)
        assertEquals(3_000.0, summary.value, 0.01)
        // Before, the time grew with the square of the number of cards, to several seconds. Now it's some hundredths of one.
        assertTrue("took $took ms", took < 1_500)
    }
}
