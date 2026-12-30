package com.mtgscanner.app.data.db

import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import com.mtgscanner.app.data.PastGame
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardmarketPrice
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.Executors

// ---------- Tables ----------

@Entity(tableName = "history", indices = [Index("cardId")])
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: String,
    val scannedAt: Long,
)

/** Foil and normal copies of a card are counted separately. */
@Entity(tableName = "collection", primaryKeys = ["cardId", "foil"])
data class CollectionEntry(
    val cardId: String,
    val foil: Boolean,
    val quantity: Int,
)

@Entity(tableName = "decks")
data class Deck(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    /** A [com.mtgscanner.app.data.DeckFormat] key, or null when no format is set. */
    val format: String? = null,
    /** Estimated Commander bracket. Null when it hasn't been worked out since the deck last changed. */
    val bracket: Int? = null,
    val bracketAt: Long? = null,
    /** What the deck is about, in its owner's words. */
    @ColumnInfo(defaultValue = "") val tags: List<String> = emptyList(),
)

/** What a card does, as comma-separated [com.mtgscanner.app.data.CardTag] names. */
@Entity(tableName = "card_tags")
data class CardTags(@PrimaryKey val oracleId: String, val tags: String)

@Entity(tableName = "deck_cards", primaryKeys = ["deckId", "cardId", "foil"], indices = [Index("cardId")])
data class DeckCard(
    val deckId: Long,
    val cardId: String,
    val foil: Boolean,
    val quantity: Int,
    @ColumnInfo(defaultValue = "0") val commander: Boolean = false,
    /** How many of [quantity] are still to be got. The rest are in the collection. */
    @ColumnInfo(defaultValue = "0") val wanted: Int = 0,
)

/** Where a card is kept beside a deck, without being in it. */
enum class Board(val label: String) { SIDE("Sideboard"), MAYBE("Maybe") }

/** A card beside a deck. It's only a list, so it says nothing about the collection. */
@Entity(tableName = "side_cards", primaryKeys = ["deckId", "cardId", "board"])
data class SideCard(val deckId: Long, val cardId: String, val board: Board, val quantity: Int)

/** What its owner wrote about a deck. */
@Entity(tableName = "deck_notes")
data class DeckNote(@PrimaryKey val deckId: Long, val text: String)

/** Copies that were put in a deck or taken out of it. */
@Entity(tableName = "deck_changes", indices = [Index("deckId")])
data class DeckChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deckId: Long,
    val cardId: String,
    val foil: Boolean,
    val delta: Int,
    /** Whether the copy led the deck when it was taken out. */
    val commander: Boolean,
    val at: Long,
)

/** What's known about some of the owned copies of a card. An empty [condition] or [language] wasn't given. */
@Entity(tableName = "copy_details", primaryKeys = ["cardId", "foil", "condition", "language"])
data class CopyDetail(val cardId: String, val foil: Boolean, val condition: String, val language: String, val quantity: Int)

/** Something the owner wants to remember a card by. */
@Entity(tableName = "card_labels", primaryKeys = ["cardId", "label"])
data class CardLabel(val cardId: String, val label: String, val addedAt: Long)

/** An opened booster box, or a run of loose boosters. Holds one folder per pack. */
@Entity(tableName = "boxes")
data class BoosterBox(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Set the packs come from. Helps the scanner pick the right printing. */
    val setCode: String?,
    val cardmarketId: Int?,
    val createdAt: Long,
)

@Entity(tableName = "packs", indices = [Index("boxId")])
data class Pack(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val boxId: Long,
    /** 1-based. Boosters and box toppers are numbered separately. */
    val number: Int,
    val topper: Boolean,
)

/** One physical card pulled from a pack. */
@Entity(tableName = "pack_cards", indices = [Index("packId"), Index("cardId")])
data class PackCard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packId: Long,
    val cardId: String,
    val foil: Boolean,
    val addedAt: Long,
)

/** A binder, box or the like that holds part of the collection. */
@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

/** Copies kept in a folder. They're in the collection too, and never number more than it holds. */
@Entity(tableName = "folder_cards", primaryKeys = ["folderId", "cardId", "foil"], indices = [Index("cardId")])
data class FolderCard(
    val folderId: Long,
    val cardId: String,
    val foil: Boolean,
    val quantity: Int,
)

/** A set whose full card list has been downloaded into the cards table. */
@Entity(tableName = "card_sets")
data class CardSet(
    @PrimaryKey val code: String,
    /** ISO date. */
    val released: String,
    /** Cards with different names. */
    val cards: Int,
    val versions: Int,
    val fetchedAt: Long,
)

/** A run of scanning. */
@Entity(tableName = "sessions")
data class ScanSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    /** Later scans start a new session. */
    val finished: Boolean = false,
)

/** One physical card scanned in a session, and where it was put. */
@Entity(tableName = "session_cards", indices = [Index("sessionId"), Index("cardId")])
data class SessionCard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val cardId: String,
    val foil: Boolean,
    val scannedAt: Long,
    @Embedded val filing: Filing,
    /** The missing card of its deck that this one filled in for, so that taking it out lists that as missing again. */
    @Embedded(prefix = "filled_") val filled: FilledSlot? = null,
)

data class FilledSlot(val cardId: String, val foil: Boolean)

/** Someone who plays, with a record of their own. */
@Entity(tableName = "players")
data class PlayerProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** An index into the seat colours. */
    val colour: Int,
    val createdAt: Long,
)

/** How one game went for a player and their deck. At least one of the two is known. */
@Entity(tableName = "played_games", indices = [Index("deckId"), Index("playerId")])
data class PlayedGame(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deckId: Long?,
    val playerId: Long?,
    /** What the deck was called, kept for when it's gone. */
    val deckName: String?,
    val playedAt: Long,
    val result: GameResult,
    /** Names of the other players and their decks. Empty when it was added by hand. */
    val opponents: String,
)

/** What the account knows about a row. [com.mtgscanner.app.sync.SyncStore] explains and fills it. */
@Entity(tableName = "sync_records")
data class SyncRecord(@PrimaryKey val key: String, val localId: Long?, val value: String?, val base: String?, val at: Long)

/** The account this phone last matched. Has one row at most. */
@Entity(tableName = "sync_account")
data class SyncAccount(@PrimaryKey val id: Int, val uid: String, val revisions: String)

/** Where a scanned card is kept. Nowhere yet by default. */
data class Filing(
    val owned: Boolean = false,
    /** Cards in folders and decks are always owned too. */
    val folderId: Long? = null,
    val deckId: Long? = null,
)

// ---------- Query results ----------

data class FolderSummary(
    val id: Long,
    val name: String,
    val cardCount: Int,
    val value: Double,
    /** Pictures of the dearest card. */
    val coverImages: String?,
    val coverArtist: String?,
) {
    val coverUrl: String? get() = artUrl(coverImages)
}

data class CardFinish(val cardId: String, val foil: Boolean)

data class FolderQuantity(val folderId: Long, val name: String, val foil: Boolean, val quantity: Int)

data class SessionSummary(
    @Embedded val session: ScanSession,
    val cardCount: Int,
    /** Cards that haven't been put anywhere. */
    val unfiled: Int,
    val lastScanAt: Long,
    val value: Double,
) {
    /** Whether the next scan joins this session. */
    fun isOpen(now: Long = System.currentTimeMillis()) = !session.finished && now - lastScanAt < SESSION_GAP_MS
}

/** A pause this long starts a new session. */
const val SESSION_GAP_MS = 3 * 60 * 60 * 1000L

data class SessionCardItem(
    @Embedded val card: Card,
    val sessionCardId: Long,
    val foil: Boolean,
    @Embedded val filing: Filing,
    val folderName: String?,
    val deckName: String?,
)

/** How much of a set is in the collection. The totals are null until its card list is downloaded. */
data class SetProgress(
    val code: String,
    val name: String,
    val ownedCards: Int,
    val value: Double,
    val released: String?,
    val totalCards: Int?,
    val fetchedAt: Long?,
)

/** A card in a set, and how many copies are owned. */
data class SetCard(@Embedded val card: Card, val quantity: Int)

/** Just the artwork from a card's stored pictures. Scryfall image URLs differ only by the size folder. */
fun artUrl(images: String?) = images?.lines()?.first()?.ifEmpty { null }?.replace("/normal/", "/art_crop/")

data class BoxSummary(
    @Embedded val box: BoosterBox,
    val packCount: Int,
    val openedCount: Int,
    val cardCount: Int,
    val value: Double,
)

data class PackSummary(
    @Embedded val pack: Pack,
    val boxName: String,
    val cardCount: Int,
    val value: Double,
)

data class PackCardItem(
    @Embedded val card: Card,
    val packCardId: Long,
    val foil: Boolean,
)

/** What the scanner needs to know about the pack it is filling. */
data class PackTarget(val packId: Long, val setCode: String?)

data class HistoryItem(
    @Embedded val card: Card,
    val historyId: Long,
    val scannedAt: Long,
)

/** A card in the collection. */
data class CardWithQuantity(
    @Embedded val card: Card,
    val foil: Boolean,
    val quantity: Int,
)

/** A card in a deck. */
data class DeckCardItem(
    @Embedded val card: Card,
    val foil: Boolean,
    val quantity: Int,
    val commander: Boolean,
    /** How many of [quantity] aren't owned yet. */
    val wanted: Int = 0,
)

/** A card beside a deck. */
data class SideCardItem(@Embedded val card: Card, val board: Board, val quantity: Int)

data class DeckChangeItem(@Embedded val card: Card, val changeId: Long, val foil: Boolean, val delta: Int, val commander: Boolean, val at: Long)

data class StoredTags(val cardId: String, val tags: String)

data class PlayerSummary(
    val id: Long,
    val name: String,
    val colour: Int,
    @Embedded val record: GameRecord,
)

data class DeckSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val format: String?,
    val bracket: Int?,
    val bracketAt: Long?,
    val tags: List<String>,
    val cardCount: Int,
    val wanted: Int,
    /** Pictures of the commander, or of the dearest card when there's none. One per line, as cards store them. */
    val coverImages: String?,
    val coverArtist: String?,
    /** The colour letters of its commanders, or of every card when there's none, over and over. Null if no card's are known. */
    val identities: String?,
    @Embedded val record: GameRecord,
) {
    /** In WUBRG order. Empty for colourless, and null when unknown. */
    val colours: String? get() = identities?.let { "WUBRG".filter { c -> c in it } }

    val coverUrl: String? get() = artUrl(coverImages)
}

data class DeckQuantity(
    val deckId: Long,
    val name: String,
    val foil: Boolean,
    val quantity: Int,
    val wanted: Int,
)

data class FinishQuantity(val foil: Boolean, val quantity: Int)

/** A pack that holds a card. */
data class PackPlace(
    val packCardId: Long,
    val foil: Boolean,
    val boxName: String,
    @Embedded val pack: Pack,
)

// ---------- SQL shared by several queries ----------

/** Value of one pulled card (pc) given its cached prices (c). */
private const val PACK_CARD_VALUE = """COALESCE(SUM(CAST(
    CASE WHEN pc.foil THEN COALESCE(c.priceEurFoil, c.priceEur) ELSE COALESCE(c.priceEur, c.priceEurFoil) END
    AS REAL)), 0.0)"""

/** As above, for every copy counted by a quantity (q). */
private const val COPIES_VALUE = """COALESCE(SUM(q.quantity * CAST(
    CASE WHEN q.foil THEN COALESCE(c.priceEurFoil, c.priceEur) ELSE COALESCE(c.priceEur, c.priceEurFoil) END
    AS REAL)), 0.0)"""

/** Owned copies of `e` that decks list. */
private const val IN_DECKS = """COALESCE((SELECT SUM(d.quantity - d.wanted) FROM deck_cards d
    WHERE d.cardId = e.cardId AND d.foil = e.foil), 0)"""

private const val PACK_SUMMARY = """SELECT p.*, b.name AS boxName, COUNT(pc.id) AS cardCount, $PACK_CARD_VALUE AS value
    FROM packs p JOIN boxes b ON b.id = p.boxId
    LEFT JOIN pack_cards pc ON pc.packId = p.id LEFT JOIN cards c ON c.id = pc.cardId"""

/** Copies the price guide onto cached cards: the trend price, or the nearest thing to it. */
private const val APPLY_PRICES = """UPDATE cards SET
    priceEur = COALESCE((SELECT printf('%.2f', COALESCE(trend, avg30, low)) FROM cardmarket_prices
        WHERE productId = cards.cardmarketId AND COALESCE(trend, avg30, low) IS NOT NULL), priceEur),
    priceEurFoil = COALESCE((SELECT printf('%.2f', COALESCE(foilTrend, foilAvg30, foilLow)) FROM cardmarket_prices
        WHERE productId = cards.cardmarketId AND COALESCE(foilTrend, foilAvg30, foilLow) IS NOT NULL), priceEurFoil)
    WHERE cardmarketId IN (SELECT productId FROM cardmarket_prices)"""

// ---------- DAO ----------

@Dao
interface MtgDao {
    // Cards
    @Upsert suspend fun upsertCard(card: Card)

    @Query("SELECT * FROM cards WHERE id = :id")
    fun observeCard(id: String): Flow<Card?>

    @Query("SELECT * FROM cards WHERE id = :id") suspend fun getCard(id: String): Card?
    @Query("SELECT * FROM cards WHERE id IN (:ids)") suspend fun getCards(ids: List<String>): List<Card>
    /** Cards that came with an account, but whose details haven't been downloaded. */
    @Query(
        """SELECT cardId FROM (SELECT cardId FROM collection UNION SELECT cardId FROM deck_cards UNION SELECT cardId FROM pack_cards
           UNION SELECT cardId FROM session_cards UNION SELECT cardId FROM history
           UNION SELECT cardId FROM side_cards UNION SELECT cardId FROM deck_changes) WHERE cardId NOT IN (SELECT id FROM cards)"""
    )
    suspend fun cardsWithoutDetails(): List<String>

    /** Skips cards that are only here as part of a set's list. */
    @Query(
        """SELECT id FROM cards WHERE cardmarketId IS NULL AND id IN (SELECT cardId FROM history
           UNION SELECT cardId FROM collection UNION SELECT cardId FROM deck_cards UNION SELECT cardId FROM pack_cards)"""
    )
    suspend fun cardsWithoutCardmarketId(): List<String>
    @Upsert suspend fun upsertCards(cards: List<Card>)

    // Cardmarket prices
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertPrices(prices: List<CardmarketPrice>)
    @Query("SELECT productId FROM cardmarket_prices") suspend fun priceIds(): List<Int>
    @Query("DELETE FROM cardmarket_prices WHERE productId IN (:ids)") suspend fun deletePrices(ids: List<Int>)
    @Query("SELECT id FROM cards") suspend fun cardIds(): List<String>
    @Query(APPLY_PRICES) suspend fun applyPrices()
    @Query("$APPLY_PRICES AND id IN (:cardIds)") suspend fun applyPrices(cardIds: List<String>)
    @Query("$APPLY_PRICES AND id = :cardId") suspend fun applyPrices(cardId: String)

    @Query("SELECT * FROM cardmarket_prices WHERE productId = :productId")
    fun observePrice(productId: Int): Flow<CardmarketPrice?>

    // Booster boxes
    @Query(
        """SELECT b.*, COUNT(DISTINCT p.id) AS packCount, COUNT(DISTINCT pc.packId) AS openedCount,
           COUNT(pc.id) AS cardCount, $PACK_CARD_VALUE AS value
           FROM boxes b LEFT JOIN packs p ON p.boxId = b.id
           LEFT JOIN pack_cards pc ON pc.packId = p.id LEFT JOIN cards c ON c.id = pc.cardId
           GROUP BY b.id ORDER BY b.createdAt DESC"""
    )
    fun observeBoxes(): Flow<List<BoxSummary>>

    @Insert suspend fun insertBox(box: BoosterBox): Long
    @Insert suspend fun insertPacks(packs: List<Pack>)

    @Transaction
    suspend fun createBox(box: BoosterBox, packs: Int, toppers: Int): Long {
        val boxId = insertBox(box)
        insertPacks(
            (1..packs).map { Pack(boxId = boxId, number = it, topper = false) } +
                (1..toppers).map { Pack(boxId = boxId, number = it, topper = true) }
        )
        return boxId
    }

    @Query("SELECT COALESCE(MAX(number), 0) FROM packs WHERE boxId = :boxId AND topper = 0")
    suspend fun lastPackNumber(boxId: Long): Int

    @Transaction
    suspend fun addPack(boxId: Long) =
        insertPacks(listOf(Pack(boxId = boxId, number = lastPackNumber(boxId) + 1, topper = false)))

    @Query("UPDATE boxes SET name = :name WHERE id = :id") suspend fun renameBox(id: Long, name: String)

    @Query("DELETE FROM pack_cards WHERE packId IN (SELECT id FROM packs WHERE boxId = :boxId)")
    suspend fun deleteBoxCards(boxId: Long)
    @Query("DELETE FROM packs WHERE boxId = :boxId") suspend fun deleteBoxPacks(boxId: Long)
    @Query("DELETE FROM boxes WHERE id = :boxId") suspend fun deleteBoxRow(boxId: Long)

    @Transaction
    suspend fun deleteBox(boxId: Long) {
        deleteBoxCards(boxId)
        deleteBoxPacks(boxId)
        deleteBoxRow(boxId)
    }

    // Packs
    @Query("$PACK_SUMMARY WHERE p.boxId = :boxId GROUP BY p.id ORDER BY p.topper, p.number")
    fun observePacks(boxId: Long): Flow<List<PackSummary>>

    @Query("$PACK_SUMMARY WHERE p.id = :packId GROUP BY p.id")
    fun observePack(packId: Long): Flow<PackSummary?>

    @Query(
        """SELECT n.id FROM packs n JOIN packs p ON p.boxId = n.boxId
           WHERE p.id = :packId AND (n.topper > p.topper OR (n.topper = p.topper AND n.number > p.number))
           ORDER BY n.topper, n.number LIMIT 1"""
    )
    fun observeNextPackId(packId: Long): Flow<Long?>

    @Query("SELECT p.id AS packId, b.setCode FROM packs p JOIN boxes b ON b.id = p.boxId WHERE p.id = :packId")
    suspend fun getPackTarget(packId: Long): PackTarget?

    @Query(
        """SELECT c.*, pc.id AS packCardId, pc.foil FROM pack_cards pc
           JOIN cards c ON c.id = pc.cardId WHERE pc.packId = :packId ORDER BY pc.id DESC"""
    )
    fun observePackCards(packId: Long): Flow<List<PackCardItem>>

    @Insert suspend fun insertPackCard(card: PackCard): Long
    @Query("SELECT * FROM pack_cards WHERE id = :id") suspend fun getPackCard(id: Long): PackCard?
    @Query("DELETE FROM pack_cards WHERE id = :id") suspend fun deletePackCard(id: Long)
    @Query("UPDATE pack_cards SET cardId = :cardId, foil = :foil WHERE id = :id")
    suspend fun setPackCard(id: Long, cardId: String, foil: Boolean)

    @Query(
        """SELECT pc.id AS packCardId, pc.foil, b.name AS boxName, p.* FROM pack_cards pc
           JOIN packs p ON p.id = pc.packId JOIN boxes b ON b.id = p.boxId
           WHERE pc.cardId = :cardId ORDER BY pc.id DESC"""
    )
    suspend fun getPackPlaces(cardId: String): List<PackPlace>

    // History
    @Insert suspend fun insertHistory(entry: HistoryEntry)

    @Query(
        """SELECT c.*, h.id AS historyId, h.scannedAt FROM history h
           JOIN cards c ON c.id = h.cardId ORDER BY h.scannedAt DESC"""
    )
    fun observeHistory(): Flow<List<HistoryItem>>

    /** Corrects the latest scan of a card. */
    @Query("UPDATE history SET cardId = :newId WHERE id = (SELECT MAX(id) FROM history WHERE cardId = :oldId)")
    suspend fun correctHistory(oldId: String, newId: String)

    @Query("DELETE FROM history WHERE id = :id") suspend fun deleteHistory(id: Long)
    @Query("DELETE FROM history") suspend fun clearHistory()

    // Collection
    @Query(
        """SELECT c.*, e.foil, e.quantity FROM collection e
           JOIN cards c ON c.id = e.cardId ORDER BY c.name, c.setCode, c.collectorNumber, e.foil"""
    )
    fun observeCollection(): Flow<List<CardWithQuantity>>

    @Query("SELECT foil, quantity FROM collection WHERE cardId = :cardId ORDER BY foil")
    fun observeOwned(cardId: String): Flow<List<FinishQuantity>>

    @Upsert suspend fun upsertCollection(entry: CollectionEntry)
    @Query("DELETE FROM collection WHERE cardId = :cardId AND foil = :foil")
    suspend fun deleteCollection(cardId: String, foil: Boolean)

    // Sets
    @Query(
        """SELECT c.setCode AS code, MAX(c.setName) AS name, COUNT(DISTINCT c.name) AS ownedCards,
           $COPIES_VALUE AS value, s.released, s.cards AS totalCards, s.fetchedAt
           FROM collection q JOIN cards c ON c.id = q.cardId LEFT JOIN card_sets s ON s.code = c.setCode
           GROUP BY c.setCode ORDER BY s.released DESC, name"""
    )
    fun observeSets(): Flow<List<SetProgress>>

    @Query("SELECT * FROM card_sets WHERE code = :code") fun observeSet(code: String): Flow<CardSet?>
    @Upsert suspend fun upsertSet(set: CardSet)

    @Query(
        """SELECT c.*, COALESCE((SELECT SUM(quantity) FROM collection WHERE cardId = c.id), 0) AS quantity
           FROM cards c WHERE c.setCode = :code"""
    )
    fun observeSetCards(code: String): Flow<List<SetCard>>

    // Folders
    /** The cards are added up before the cover is looked for. Otherwise that's done again for every card, which takes seconds for a big folder. */
    @Query(
        """SELECT t.*, cover.imageUrls AS coverImages, cover.artist AS coverArtist
           FROM (SELECT f.id, f.name, COALESCE(SUM(q.quantity), 0) AS cardCount, $COPIES_VALUE AS value
               FROM folders f LEFT JOIN folder_cards q ON q.folderId = f.id LEFT JOIN cards c ON c.id = q.cardId GROUP BY f.id) t
           LEFT JOIN cards cover ON cover.id = (
               SELECT y.id FROM folder_cards x JOIN cards y ON y.id = x.cardId WHERE x.folderId = t.id
               ORDER BY CAST(COALESCE(y.priceEur, y.priceEurFoil) AS REAL) DESC, y.name LIMIT 1)
           ORDER BY t.name COLLATE NOCASE"""
    )
    fun observeFolders(): Flow<List<FolderSummary>>

    @Query("SELECT * FROM folders WHERE id = :id") fun observeFolder(id: Long): Flow<Folder?>

    @Query(
        """SELECT c.*, f.foil, f.quantity FROM folder_cards f JOIN cards c ON c.id = f.cardId
           WHERE f.folderId = :folderId ORDER BY c.name, c.setCode, c.collectorNumber, f.foil"""
    )
    fun observeFolderCards(folderId: Long): Flow<List<CardWithQuantity>>

    /** The copies that decks use, however many decks there are. Can include zeroes. */
    @Query(
        """SELECT c.*, e.foil, MIN(e.quantity, $IN_DECKS) AS quantity
           FROM collection e JOIN cards c ON c.id = e.cardId ORDER BY c.name, c.setCode, c.collectorNumber, e.foil"""
    )
    fun observeInDecks(): Flow<List<CardWithQuantity>>

    /** The collection, counting only copies that are in neither a folder nor a deck. Can include zeroes. */
    @Query(
        """SELECT c.*, e.foil, e.quantity - $IN_DECKS - COALESCE((SELECT SUM(f.quantity) FROM folder_cards f
               WHERE f.cardId = e.cardId AND f.foil = e.foil), 0) AS quantity
           FROM collection e JOIN cards c ON c.id = e.cardId ORDER BY c.name, c.setCode, c.collectorNumber, e.foil"""
    )
    fun observeUnsorted(): Flow<List<CardWithQuantity>>

    @Query(
        """SELECT f.id AS folderId, f.name, fc.foil, fc.quantity FROM folder_cards fc
           JOIN folders f ON f.id = fc.folderId WHERE fc.cardId = :cardId ORDER BY f.name, fc.foil"""
    )
    fun observeFoldersForCard(cardId: String): Flow<List<FolderQuantity>>

    @Query("SELECT * FROM folder_cards WHERE cardId = :cardId AND foil = :foil ORDER BY folderId DESC")
    suspend fun getFolderCards(cardId: String, foil: Boolean): List<FolderCard>

    @Query("SELECT DISTINCT f.cardId, f.foil FROM folder_cards f JOIN deck_cards d ON d.cardId = f.cardId AND d.foil = f.foil")
    suspend fun getFiledAndInDecks(): List<CardFinish>

    @Insert suspend fun insertFolder(folder: Folder): Long
    @Upsert suspend fun upsertFolderCard(card: FolderCard)
    @Query("DELETE FROM folder_cards WHERE folderId = :folderId AND cardId = :cardId AND foil = :foil")
    suspend fun deleteFolderCard(folderId: Long, cardId: String, foil: Boolean)
    @Query("UPDATE folders SET name = :name WHERE id = :id") suspend fun renameFolder(id: Long, name: String)
    @Query("DELETE FROM folders WHERE id = :id") suspend fun deleteFolderRow(id: Long)
    @Query("DELETE FROM folder_cards WHERE folderId = :id") suspend fun deleteFolderCards(id: Long)
    @Query("UPDATE session_cards SET folderId = NULL WHERE folderId = :id") suspend fun forgetFolder(id: Long)

    @Transaction
    suspend fun deleteFolder(id: Long) {
        deleteFolderCards(id)
        forgetFolder(id)
        deleteFolderRow(id)
    }

    // Sessions
    @Query(
        """SELECT s.*, COUNT(pc.id) AS cardCount,
           SUM(pc.owned = 0) AS unfiled, MAX(pc.scannedAt) AS lastScanAt, $PACK_CARD_VALUE AS value
           FROM sessions s JOIN session_cards pc ON pc.sessionId = s.id JOIN cards c ON c.id = pc.cardId
           GROUP BY s.id ORDER BY s.startedAt DESC, s.id DESC"""
    )
    fun observeSessions(): Flow<List<SessionSummary>>

    @Query(
        """SELECT c.*, sc.id AS sessionCardId, sc.foil, sc.owned, sc.folderId, sc.deckId,
           f.name AS folderName, d.name AS deckName
           FROM session_cards sc JOIN cards c ON c.id = sc.cardId
           LEFT JOIN folders f ON f.id = sc.folderId LEFT JOIN decks d ON d.id = sc.deckId
           WHERE sc.sessionId = :sessionId ORDER BY sc.id DESC"""
    )
    fun observeSessionCards(sessionId: Long): Flow<List<SessionCardItem>>

    @Insert suspend fun insertSession(session: ScanSession): Long
    @Insert suspend fun insertSessionCard(card: SessionCard): Long
    @Update suspend fun updateSessionCard(card: SessionCard)
    @Query("SELECT * FROM session_cards WHERE id = :id") suspend fun getSessionCard(id: Long): SessionCard?
    @Query("SELECT * FROM session_cards WHERE cardId = :cardId AND owned = 0 ORDER BY id DESC") suspend fun getUnfiled(cardId: String): List<SessionCard>
    @Query("DELETE FROM session_cards WHERE id = :id") suspend fun deleteSessionCard(id: Long)
    @Query("UPDATE sessions SET finished = 1 WHERE id = :id") suspend fun finishSession(id: Long)
    @Query("DELETE FROM sessions WHERE id = :id") suspend fun deleteSessionRow(id: Long)
    @Query("DELETE FROM session_cards WHERE sessionId = :id") suspend fun deleteSessionCards(id: Long)

    @Transaction
    suspend fun deleteSession(id: Long) {
        deleteSessionCards(id)
        deleteSessionRow(id)
    }

    /** The latest scan of a card that was put in the given place. */
    @Query(
        """SELECT * FROM session_cards WHERE cardId = :cardId AND foil = :foil AND
           CASE WHEN :deckId IS NOT NULL THEN deckId = :deckId
                WHEN :folderId IS NOT NULL THEN folderId = :folderId ELSE owned END
           ORDER BY (:deckId IS NULL AND deckId IS NOT NULL), id DESC LIMIT 1"""
    )
    suspend fun findSessionCard(cardId: String, foil: Boolean, folderId: Long?, deckId: Long?): SessionCard?

    // Decks
    /** Added up before the rest is looked for, as for folders. */
    @Query(
        """SELECT d.*, cover.imageUrls AS coverImages, cover.artist AS coverArtist,
           (SELECT GROUP_CONCAT(c.colorIdentity, '') FROM deck_cards x JOIN cards c ON c.id = x.cardId WHERE x.deckId = d.id
               AND x.commander = (SELECT MAX(y.commander) FROM deck_cards y WHERE y.deckId = d.id)) AS identities,
           (SELECT COUNT(*) FROM played_games r WHERE r.deckId = d.id AND r.result = 'WIN') AS wins,
           (SELECT COUNT(*) FROM played_games r WHERE r.deckId = d.id AND r.result = 'LOSS') AS losses,
           (SELECT COUNT(*) FROM played_games r WHERE r.deckId = d.id AND r.result = 'DRAW') AS draws
           FROM (SELECT e.id, e.name, e.createdAt, e.format, e.bracket, e.bracketAt, e.tags, COALESCE(SUM(dc.quantity), 0) AS cardCount,
               COALESCE(SUM(dc.wanted), 0) AS wanted FROM decks e LEFT JOIN deck_cards dc ON dc.deckId = e.id GROUP BY e.id) d
           LEFT JOIN cards cover ON cover.id = (
               SELECT c.id FROM deck_cards x JOIN cards c ON c.id = x.cardId WHERE x.deckId = d.id
               ORDER BY x.commander DESC, CAST(COALESCE(c.priceEur, c.priceEurFoil) AS REAL) DESC, c.name LIMIT 1)
           ORDER BY d.createdAt DESC"""
    )
    fun observeDecks(): Flow<List<DeckSummary>>

    @Query("SELECT * FROM decks WHERE id = :id") fun observeDeck(id: Long): Flow<Deck?>

    @Insert suspend fun insertDeck(deck: Deck): Long
    @Query("UPDATE decks SET name = :name WHERE id = :id") suspend fun renameDeck(id: Long, name: String)
    @Query("DELETE FROM decks WHERE id = :id") suspend fun deleteDeckRow(id: Long)
    @Query("DELETE FROM deck_cards WHERE deckId = :id") suspend fun deleteDeckCards(id: Long)
    @Query("UPDATE session_cards SET deckId = NULL WHERE deckId = :id") suspend fun forgetDeck(id: Long)

    @Transaction
    suspend fun deleteDeck(id: Long) {
        deleteDeckCards(id)
        forgetDeck(id)
        deleteDeckGames(id)
        forgetDeckInGames(id)
        deleteSideCards(id)
        deleteNote(id)
        deleteChanges(id)
        deleteDeckRow(id)
    }

    // Beside decks
    @Query(
        """SELECT c.*, s.board, s.quantity FROM side_cards s JOIN cards c ON c.id = s.cardId
           WHERE s.deckId = :deckId ORDER BY c.name, c.setCode, c.collectorNumber"""
    )
    fun observeSideCards(deckId: Long): Flow<List<SideCardItem>>
    @Upsert suspend fun upsertSideCard(card: SideCard)
    @Query("DELETE FROM side_cards WHERE deckId = :deckId AND cardId = :cardId AND board = :board")
    suspend fun deleteSideCard(deckId: Long, cardId: String, board: Board)
    @Query("DELETE FROM side_cards WHERE deckId = :deckId") suspend fun deleteSideCards(deckId: Long)

    @Query("SELECT text FROM deck_notes WHERE deckId = :deckId") fun observeNote(deckId: Long): Flow<String?>
    @Upsert suspend fun upsertNote(note: DeckNote)
    @Query("DELETE FROM deck_notes WHERE deckId = :deckId") suspend fun deleteNote(deckId: Long)

    // Deck history
    @Query(
        """SELECT c.*, h.id AS changeId, h.foil, h.delta, h.commander, h.at FROM deck_changes h JOIN cards c ON c.id = h.cardId
           WHERE h.deckId = :deckId ORDER BY h.at DESC, h.id DESC"""
    )
    fun observeChanges(deckId: Long): Flow<List<DeckChangeItem>>
    @Query("SELECT * FROM deck_changes WHERE deckId = :deckId AND cardId = :cardId AND foil = :foil AND at > :since ORDER BY at DESC LIMIT 1")
    suspend fun findChange(deckId: Long, cardId: String, foil: Boolean, since: Long): DeckChange?
    @Upsert suspend fun upsertChange(change: DeckChange)
    @Query("DELETE FROM deck_changes WHERE id = :id") suspend fun deleteChange(id: Long)
    @Query("DELETE FROM deck_changes WHERE deckId = :deckId") suspend fun deleteChanges(deckId: Long)
    @Query("DELETE FROM deck_changes WHERE deckId = :deckId AND id NOT IN (SELECT id FROM deck_changes WHERE deckId = :deckId ORDER BY at DESC, id DESC LIMIT :keep)")
    suspend fun trimChanges(deckId: Long, keep: Int)

    // Copies
    @Query("SELECT * FROM copy_details ORDER BY foil, condition, language") fun observeDetails(): Flow<List<CopyDetail>>
    @Query("SELECT * FROM copy_details WHERE cardId = :cardId ORDER BY foil, condition, language") fun observeDetails(cardId: String): Flow<List<CopyDetail>>
    @Upsert suspend fun upsertDetail(detail: CopyDetail)
    @Query("DELETE FROM copy_details WHERE cardId = :cardId AND foil = :foil AND condition = :condition AND language = :language")
    suspend fun deleteDetail(cardId: String, foil: Boolean, condition: String, language: String)

    // Labels
    @Query("SELECT * FROM card_labels ORDER BY addedAt, label") fun observeLabels(): Flow<List<CardLabel>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLabel(label: CardLabel)
    @Query("DELETE FROM card_labels WHERE cardId = :cardId AND label = :label") suspend fun deleteLabel(cardId: String, label: String)

    @Insert suspend fun insertResult(result: PlayedGame): Long
    @Query("SELECT * FROM played_games WHERE deckId = :deckId ORDER BY playedAt DESC, id DESC")
    fun observeResults(deckId: Long): Flow<List<PlayedGame>>
    @Query("SELECT * FROM played_games WHERE opponents != ''") fun observeGamesWithOthers(): Flow<List<PlayedGame>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertPastGame(game: PastGame)
    @Query("SELECT * FROM past_games") fun observePastGames(): Flow<List<PastGame>>
    @Query("DELETE FROM past_games WHERE endedAt = :at") suspend fun deletePastGame(at: Long)
    @Query("DELETE FROM played_games WHERE playedAt BETWEEN :from AND :to AND opponents != ''") suspend fun deleteResultsBetween(from: Long, to: Long)
    @Query("DELETE FROM played_games WHERE id = :id") suspend fun deleteResult(id: Long)
    // A game goes once neither its deck nor its player is left.
    @Query("DELETE FROM played_games WHERE deckId = :deckId AND playerId IS NULL") suspend fun deleteDeckGames(deckId: Long)
    @Query("UPDATE played_games SET deckId = NULL WHERE deckId = :deckId") suspend fun forgetDeckInGames(deckId: Long)

    // Players
    @Query(
        """SELECT p.id, p.name, p.colour,
           (SELECT COUNT(*) FROM played_games r WHERE r.playerId = p.id AND r.result = 'WIN') AS wins,
           (SELECT COUNT(*) FROM played_games r WHERE r.playerId = p.id AND r.result = 'LOSS') AS losses,
           (SELECT COUNT(*) FROM played_games r WHERE r.playerId = p.id AND r.result = 'DRAW') AS draws
           FROM players p ORDER BY p.name COLLATE NOCASE, p.id"""
    )
    fun observePlayers(): Flow<List<PlayerSummary>>
    @Query("SELECT * FROM played_games WHERE playerId = :playerId ORDER BY playedAt DESC, id DESC")
    fun observePlayerGames(playerId: Long): Flow<List<PlayedGame>>
    @Insert suspend fun insertPlayer(player: PlayerProfile): Long
    @Query("UPDATE players SET name = :name, colour = :colour WHERE id = :id")
    suspend fun updatePlayer(id: Long, name: String, colour: Int)
    @Query("DELETE FROM players WHERE id = :id") suspend fun deletePlayerRow(id: Long)
    @Query("DELETE FROM played_games WHERE playerId = :id AND deckId IS NULL") suspend fun deletePlayerGames(id: Long)
    @Query("UPDATE played_games SET playerId = NULL WHERE playerId = :id") suspend fun forgetPlayerInGames(id: Long)

    @Transaction
    suspend fun deletePlayer(id: Long) {
        deletePlayerGames(id)
        forgetPlayerInGames(id)
        deletePlayerRow(id)
    }

    @Query(
        """SELECT c.*, dc.foil, dc.quantity, dc.commander, dc.wanted FROM deck_cards dc
           JOIN cards c ON c.id = dc.cardId WHERE dc.deckId = :deckId
           ORDER BY dc.commander DESC, c.name, c.setCode, c.collectorNumber, dc.foil"""
    )
    fun observeDeckCards(deckId: Long): Flow<List<DeckCardItem>>

    @Query("UPDATE decks SET format = :format WHERE id = :id") suspend fun setDeckFormat(id: Long, format: String?)

    @Query("UPDATE decks SET bracket = :bracket, bracketAt = :at WHERE id = :id")
    suspend fun setBracket(id: Long, bracket: Int?, at: Long?)

    @Query("UPDATE decks SET tags = :tags WHERE id = :id") suspend fun setDeckTags(id: Long, tags: List<String>)

    // Card tags
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertTags(tags: List<CardTags>)
    @Query("SELECT EXISTS (SELECT 1 FROM card_tags)") suspend fun hasTags(): Boolean
    @Query("SELECT oracleId FROM card_tags") suspend fun tagIds(): List<String>
    @Query("DELETE FROM card_tags WHERE oracleId IN (:ids)") suspend fun deleteTags(ids: List<String>)

    @Query(
        """SELECT c.id AS cardId, t.tags FROM cards c JOIN card_tags t ON t.oracleId = c.oracleId
           WHERE c.id IN (SELECT cardId FROM collection UNION SELECT cardId FROM deck_cards)"""
    )
    fun observeTags(): Flow<List<StoredTags>>

    @Query("SELECT c.id AS cardId, t.tags FROM cards c JOIN card_tags t ON t.oracleId = c.oracleId WHERE c.id IN (:cardIds)")
    suspend fun getTags(cardIds: List<String>): List<StoredTags>

    @Query("SELECT t.tags FROM cards c JOIN card_tags t ON t.oracleId = c.oracleId WHERE c.id = :cardId")
    fun observeTags(cardId: String): Flow<String?>

    @Query(
        """SELECT id FROM cards WHERE oracleId IS NULL AND
           id IN (SELECT cardId FROM collection UNION SELECT cardId FROM deck_cards)"""
    )
    suspend fun cardsWithoutOracleId(): List<String>

    @Query("SELECT * FROM deck_cards") suspend fun getAllDeckCards(): List<DeckCard>
    @Query("SELECT * FROM deck_cards") fun observeAllDeckCards(): Flow<List<DeckCard>>

    /** Every card that's owned or in a deck. */
    @Query("SELECT * FROM cards WHERE id IN (SELECT cardId FROM collection UNION SELECT cardId FROM deck_cards)")
    fun observeKeptCards(): Flow<List<Card>>

    @Query("UPDATE deck_cards SET commander = 0 WHERE deckId = :deckId") suspend fun clearCommanders(deckId: Long)

    @Query("UPDATE deck_cards SET commander = 1 WHERE deckId = :deckId AND cardId = :cardId AND foil = :foil")
    suspend fun setCommander(deckId: Long, cardId: String, foil: Boolean)

    @Query(
        """SELECT d.id AS deckId, d.name, dc.foil, dc.quantity, dc.wanted FROM deck_cards dc
           JOIN decks d ON d.id = dc.deckId WHERE dc.cardId = :cardId ORDER BY d.name, dc.foil"""
    )
    fun observeDecksForCard(cardId: String): Flow<List<DeckQuantity>>

    @Query("SELECT * FROM deck_cards WHERE deckId = :deckId AND cardId = :cardId ORDER BY foil")
    suspend fun getDeckCards(deckId: Long, cardId: String): List<DeckCard>

    /** Every deck holding this finish of a card, newest deck first. */
    @Query("SELECT * FROM deck_cards WHERE cardId = :cardId AND foil = :foil ORDER BY deckId DESC")
    suspend fun getDecksHolding(cardId: String, foil: Boolean): List<DeckCard>

    @Upsert suspend fun upsertDeckCard(card: DeckCard)

    @Query("DELETE FROM deck_cards WHERE deckId = :deckId AND cardId = :cardId AND foil = :foil")
    suspend fun deleteDeckCard(deckId: Long, cardId: String, foil: Boolean)
}

// ---------- Database ----------

class Converters {
    @TypeConverter fun fromList(list: List<String>): String = list.joinToString("\n")
    @TypeConverter fun toList(value: String): List<String> = if (value.isEmpty()) emptyList() else value.split("\n")
}

@Database(
    entities = [
        Card::class, HistoryEntry::class, CollectionEntry::class, Deck::class, DeckCard::class,
        BoosterBox::class, Pack::class, PackCard::class, CardmarketPrice::class,
        Folder::class, FolderCard::class, CardSet::class, ScanSession::class, SessionCard::class, PlayedGame::class,
        PlayerProfile::class,
        CardTags::class, SyncRecord::class, SyncAccount::class,
        SideCard::class, DeckNote::class, DeckChange::class, CopyDetail::class, CardLabel::class, PastGame::class,
    ],
    version = 14,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class MtgDatabase : RoomDatabase() {
    abstract fun dao(): MtgDao

    companion object {
        fun create(context: Context): MtgDatabase =
            Room.databaseBuilder(context, MtgDatabase::class.java, NAME)
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
                    MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14,
                )
                // Room shares four threads for everything. With one of its own, saving never waits for lists being read.
                .setTransactionExecutor(Executors.newSingleThreadExecutor())
                .setQueryExecutor(Executors.newFixedThreadPool(4))
                .build()

        const val NAME = "mtg.db"

        /** Version 14 keeps whole games. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("CREATE TABLE past_games (endedAt INTEGER NOT NULL PRIMARY KEY, me INTEGER, game TEXT NOT NULL)")
        }

        /** Version 13 adds what's beside a deck, its notes and history, what copies are like, labels, and the tokens cards make. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                "ALTER TABLE cards ADD COLUMN tokens TEXT",
                """CREATE TABLE side_cards (deckId INTEGER NOT NULL, cardId TEXT NOT NULL, board TEXT NOT NULL,
                   quantity INTEGER NOT NULL, PRIMARY KEY(deckId, cardId, board))""",
                "CREATE TABLE deck_notes (deckId INTEGER NOT NULL PRIMARY KEY, text TEXT NOT NULL)",
                """CREATE TABLE deck_changes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, deckId INTEGER NOT NULL, cardId TEXT NOT NULL,
                   foil INTEGER NOT NULL, delta INTEGER NOT NULL, commander INTEGER NOT NULL, at INTEGER NOT NULL)""",
                "CREATE INDEX index_deck_changes_deckId ON deck_changes (deckId)",
                """CREATE TABLE copy_details (cardId TEXT NOT NULL, foil INTEGER NOT NULL, condition TEXT NOT NULL, language TEXT NOT NULL,
                   quantity INTEGER NOT NULL, PRIMARY KEY(cardId, foil, condition, language))""",
                "CREATE TABLE card_labels (cardId TEXT NOT NULL, label TEXT NOT NULL, addedAt INTEGER NOT NULL, PRIMARY KEY(cardId, label))",
            ).forEach(db::execSQL)
        }

        /** Version 12 keeps track of what is saved to an account. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                """CREATE TABLE sync_records (`key` TEXT NOT NULL PRIMARY KEY, localId INTEGER, value TEXT, base TEXT,
                   at INTEGER NOT NULL)""",
                "CREATE TABLE sync_account (id INTEGER NOT NULL PRIMARY KEY, uid TEXT NOT NULL, revisions TEXT NOT NULL)",
            ).forEach(db::execSQL)
        }

        /** Version 11 adds players, and lets a result belong to a player, a deck or both. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                """CREATE TABLE players (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                   colour INTEGER NOT NULL, createdAt INTEGER NOT NULL)""",
                """CREATE TABLE played_games (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, deckId INTEGER, playerId INTEGER,
                   deckName TEXT, playedAt INTEGER NOT NULL, result TEXT NOT NULL, opponents TEXT NOT NULL)""",
                """INSERT INTO played_games SELECT id, deckId, NULL, (SELECT name FROM decks d WHERE d.id = deckId),
                   playedAt, result, opponents FROM deck_results""",
                "DROP TABLE deck_results",
                "CREATE INDEX index_played_games_deckId ON played_games (deckId)",
                "CREATE INDEX index_played_games_playerId ON played_games (playerId)",
            ).forEach(db::execSQL)
        }

        /** Version 10 keeps each deck's results, and which missing card a scan filled in for. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                "ALTER TABLE session_cards ADD COLUMN filled_cardId TEXT",
                "ALTER TABLE session_cards ADD COLUMN filled_foil INTEGER",
                """CREATE TABLE deck_results (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, deckId INTEGER NOT NULL,
                   playedAt INTEGER NOT NULL, result TEXT NOT NULL, opponents TEXT NOT NULL)""",
                "CREATE INDEX index_deck_results_deckId ON deck_results (deckId)",
            ).forEach(db::execSQL)
        }

        /** Version 9 lets decks list cards that aren't owned yet. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) =
                db.execSQL("ALTER TABLE deck_cards ADD COLUMN wanted INTEGER NOT NULL DEFAULT 0")
        }

        /** Version 8 adds tags to cards and decks. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN oracleId TEXT")
                db.execSQL("ALTER TABLE decks ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE card_tags (oracleId TEXT NOT NULL PRIMARY KEY, tags TEXT NOT NULL)")
            }
        }

        /** Version 7 remembers each deck's bracket. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE decks ADD COLUMN bracket INTEGER")
                db.execSQL("ALTER TABLE decks ADD COLUMN bracketAt INTEGER")
            }
        }

        /** Version 6 counts cards in decks as part of the collection, adding only what isn't there already. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    """INSERT OR REPLACE INTO collection SELECT d.cardId, d.foil, SUM(d.quantity) FROM deck_cards d
                       GROUP BY d.cardId, d.foil HAVING SUM(d.quantity) > COALESCE(
                           (SELECT c.quantity FROM collection c WHERE c.cardId = d.cardId AND c.foil = d.foil), 0)""",
                    "UPDATE session_cards SET owned = 1 WHERE deckId IS NOT NULL",
                ).forEach(db::execSQL)
            }
        }

        /** Version 5 adds folders, set lists and scan sessions. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "CREATE INDEX index_cards_setCode ON cards (setCode)",
                    """CREATE TABLE folders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                       createdAt INTEGER NOT NULL)""",
                    """CREATE TABLE folder_cards (folderId INTEGER NOT NULL, cardId TEXT NOT NULL, foil INTEGER NOT NULL,
                       quantity INTEGER NOT NULL, PRIMARY KEY(folderId, cardId, foil))""",
                    "CREATE INDEX index_folder_cards_cardId ON folder_cards (cardId)",
                    """CREATE TABLE card_sets (code TEXT NOT NULL PRIMARY KEY, released TEXT NOT NULL, cards INTEGER NOT NULL,
                       versions INTEGER NOT NULL, fetchedAt INTEGER NOT NULL)""",
                    """CREATE TABLE sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, startedAt INTEGER NOT NULL,
                       finished INTEGER NOT NULL)""",
                    """CREATE TABLE session_cards (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL,
                       cardId TEXT NOT NULL, foil INTEGER NOT NULL, scannedAt INTEGER NOT NULL, owned INTEGER NOT NULL,
                       folderId INTEGER, deckId INTEGER)""",
                    "CREATE INDEX index_session_cards_sessionId ON session_cards (sessionId)",
                    "CREATE INDEX index_session_cards_cardId ON session_cards (cardId)",
                ).forEach(db::execSQL)
            }
        }

        /** Version 4 counts foil copies separately. Cards already marked foil in a pack are carried over. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val foils = """CASE WHEN COALESCE((SELECT foilOnly FROM cards WHERE id = e.cardId), 0) THEN e.quantity
                    ELSE MIN(e.quantity, (SELECT COUNT(*) FROM pack_cards pc WHERE pc.cardId = e.cardId AND pc.foil)) END"""
                listOf(
                    "ALTER TABLE collection RENAME TO collection_old",
                    """CREATE TABLE collection (cardId TEXT NOT NULL, foil INTEGER NOT NULL, quantity INTEGER NOT NULL,
                       PRIMARY KEY(cardId, foil))""",
                    "INSERT INTO collection SELECT cardId, 1, $foils FROM collection_old e WHERE $foils > 0",
                    "INSERT INTO collection SELECT cardId, 0, quantity - $foils FROM collection_old e WHERE quantity > $foils",
                    "DROP TABLE collection_old",
                    "DROP INDEX index_deck_cards_cardId",
                    "ALTER TABLE deck_cards RENAME TO deck_cards_old",
                    """CREATE TABLE deck_cards (deckId INTEGER NOT NULL, cardId TEXT NOT NULL, foil INTEGER NOT NULL,
                       quantity INTEGER NOT NULL, commander INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(deckId, cardId, foil))""",
                    "CREATE INDEX index_deck_cards_cardId ON deck_cards (cardId)",
                    """INSERT INTO deck_cards SELECT deckId, cardId,
                       COALESCE((SELECT foilOnly FROM cards WHERE id = cardId), 0), quantity, commander FROM deck_cards_old""",
                    "DROP TABLE deck_cards_old",
                ).forEach(db::execSQL)
            }
        }

        /** Version 3 adds deck formats, commanders and the card facts needed to check a deck. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "ALTER TABLE decks ADD COLUMN format TEXT",
                    "ALTER TABLE deck_cards ADD COLUMN commander INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE cards ADD COLUMN manaValue REAL",
                    "ALTER TABLE cards ADD COLUMN colorIdentity TEXT",
                    "ALTER TABLE cards ADD COLUMN legalities TEXT",
                    "ALTER TABLE cards ADD COLUMN gameChanger INTEGER NOT NULL DEFAULT 0",
                ).forEach(db::execSQL)
            }
        }

        /** Version 2 adds booster boxes and Cardmarket's price guide. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "ALTER TABLE cards ADD COLUMN cardmarketId INTEGER",
                    "ALTER TABLE cards ADD COLUMN foilOnly INTEGER NOT NULL DEFAULT 0",
                    """CREATE TABLE boxes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL,
                       setCode TEXT, cardmarketId INTEGER, createdAt INTEGER NOT NULL)""",
                    """CREATE TABLE packs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, boxId INTEGER NOT NULL,
                       number INTEGER NOT NULL, topper INTEGER NOT NULL)""",
                    "CREATE INDEX index_packs_boxId ON packs (boxId)",
                    """CREATE TABLE pack_cards (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, packId INTEGER NOT NULL,
                       cardId TEXT NOT NULL, foil INTEGER NOT NULL, addedAt INTEGER NOT NULL)""",
                    "CREATE INDEX index_pack_cards_packId ON pack_cards (packId)",
                    "CREATE INDEX index_pack_cards_cardId ON pack_cards (cardId)",
                    """CREATE TABLE cardmarket_prices (productId INTEGER NOT NULL PRIMARY KEY, low REAL, trend REAL,
                       avg30 REAL, foilLow REAL, foilTrend REAL, foilAvg30 REAL)""",
                ).forEach(db::execSQL)
            }
        }
    }
}
