package com.mtgscanner.app.data.db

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
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardmarketPrice
import kotlinx.coroutines.flow.Flow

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
)

@Entity(tableName = "deck_cards", primaryKeys = ["deckId", "cardId", "foil"], indices = [Index("cardId")])
data class DeckCard(
    val deckId: Long,
    val cardId: String,
    val foil: Boolean,
    val quantity: Int,
    @ColumnInfo(defaultValue = "0") val commander: Boolean = false,
)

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

// ---------- Query results ----------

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
)

data class DeckSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val format: String?,
    val cardCount: Int,
    /** Pictures of the commander, or of the dearest card when there's none. One per line, as cards store them. */
    val coverImages: String?,
    val coverArtist: String?,
) {
    /** Just the artwork. Scryfall image URLs differ only by the size folder. */
    val coverUrl: String? get() = coverImages?.lines()?.first()?.ifEmpty { null }?.replace("/normal/", "/art_crop/")
}

data class DeckQuantity(
    val deckId: Long,
    val name: String,
    val foil: Boolean,
    val quantity: Int,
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
    @Query("SELECT id FROM cards WHERE cardmarketId IS NULL") suspend fun cardsWithoutCardmarketId(): List<String>
    @Upsert suspend fun upsertCards(cards: List<Card>)

    // Cardmarket prices
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertPrices(prices: List<CardmarketPrice>)
    @Query("DELETE FROM cardmarket_prices") suspend fun clearPrices()
    @Query(APPLY_PRICES) suspend fun applyPrices()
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

    // Decks
    @Query(
        """SELECT d.id, d.name, d.createdAt, d.format, COALESCE(SUM(dc.quantity), 0) AS cardCount,
           cover.imageUrls AS coverImages, cover.artist AS coverArtist
           FROM decks d LEFT JOIN deck_cards dc ON dc.deckId = d.id
           LEFT JOIN cards cover ON cover.id = (
               SELECT c.id FROM deck_cards x JOIN cards c ON c.id = x.cardId WHERE x.deckId = d.id
               ORDER BY x.commander DESC, CAST(COALESCE(c.priceEur, c.priceEurFoil) AS REAL) DESC, c.name LIMIT 1)
           GROUP BY d.id ORDER BY d.createdAt DESC"""
    )
    fun observeDecks(): Flow<List<DeckSummary>>

    @Query("SELECT * FROM decks WHERE id = :id") fun observeDeck(id: Long): Flow<Deck?>

    @Insert suspend fun insertDeck(deck: Deck): Long
    @Query("UPDATE decks SET name = :name WHERE id = :id") suspend fun renameDeck(id: Long, name: String)
    @Query("DELETE FROM decks WHERE id = :id") suspend fun deleteDeckRow(id: Long)
    @Query("DELETE FROM deck_cards WHERE deckId = :id") suspend fun deleteDeckCards(id: Long)

    @Transaction
    suspend fun deleteDeck(id: Long) {
        deleteDeckCards(id)
        deleteDeckRow(id)
    }

    @Query(
        """SELECT c.*, dc.foil, dc.quantity, dc.commander FROM deck_cards dc
           JOIN cards c ON c.id = dc.cardId WHERE dc.deckId = :deckId
           ORDER BY dc.commander DESC, c.name, c.setCode, c.collectorNumber, dc.foil"""
    )
    fun observeDeckCards(deckId: Long): Flow<List<DeckCardItem>>

    @Query("UPDATE decks SET format = :format WHERE id = :id") suspend fun setDeckFormat(id: Long, format: String?)

    @Query("UPDATE deck_cards SET commander = 0 WHERE deckId = :deckId") suspend fun clearCommanders(deckId: Long)

    @Query("UPDATE deck_cards SET commander = 1 WHERE deckId = :deckId AND cardId = :cardId AND foil = :foil")
    suspend fun setCommander(deckId: Long, cardId: String, foil: Boolean)

    @Query(
        """SELECT d.id AS deckId, d.name, dc.foil, dc.quantity FROM deck_cards dc
           JOIN decks d ON d.id = dc.deckId WHERE dc.cardId = :cardId ORDER BY d.name, dc.foil"""
    )
    fun observeDecksForCard(cardId: String): Flow<List<DeckQuantity>>

    @Query("SELECT * FROM deck_cards WHERE deckId = :deckId AND cardId = :cardId ORDER BY foil")
    suspend fun getDeckCards(deckId: Long, cardId: String): List<DeckCard>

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
    ],
    version = 4,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class MtgDatabase : RoomDatabase() {
    abstract fun dao(): MtgDao

    companion object {
        fun create(context: Context): MtgDatabase =
            Room.databaseBuilder(context, MtgDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        const val NAME = "mtg.db"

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
