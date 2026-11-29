package com.example.fintrack.data

import android.content.Context
import androidx.room.*
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.fintrack.util.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTx(t: Tx): Long
    @Delete suspend fun delTx(t: Tx)
    @Query("SELECT * FROM tx ORDER BY ts DESC") fun txs(): Flow<List<Tx>>
    @Query("SELECT * FROM tx ORDER BY ts DESC") suspend fun txsNow(): List<Tx>
    @Query("SELECT * FROM tx WHERE id=:id") suspend fun tx(id: Long): Tx?
    @Query("SELECT COUNT(*) FROM tx WHERE hash=:h AND ts>:since") suspend fun hashDup(h: String, since: Long): Int
    @Query("SELECT COUNT(*) FROM tx WHERE dedup=:k AND ts BETWEEN :a AND :b") suspend fun amtDup(k: String, a: Long, b: Long): Int
    @Query("SELECT COALESCE(SUM(amount),0) FROM tx WHERE type='EXPENSE' AND ts BETWEEN :a AND :b AND (:cat='ALL' OR category=:cat)")
    suspend fun spent(a: Long, b: Long, cat: String): Double
    @Query("DELETE FROM rules") suspend fun clearRules()
    @Query("SELECT * FROM tx WHERE dedup=:k AND ts BETWEEN :a AND :b") suspend fun amtMatches(k: String, a: Long, b: Long): List<Tx>
    @Query("DELETE FROM tx") suspend fun clearTx()
    @Query("DELETE FROM accounts") suspend fun clearAccounts()
    @Query("DELETE FROM budgets") suspend fun clearBudgets()
    @Query("DELETE FROM goals") suspend fun clearGoals()
    @Query("DELETE FROM recurring") suspend fun clearRecs()

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAcc(a: Account): Long
    @Delete suspend fun delAcc(a: Account)
    @Query("SELECT * FROM accounts") fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM accounts") suspend fun accountsNow(): List<Account>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBudget(b: Budget)
    @Query("DELETE FROM budgets WHERE cat=:k") suspend fun delBudget(k: String)
    @Query("SELECT * FROM budgets") fun budgets(): Flow<List<Budget>>
    @Query("SELECT * FROM budgets") suspend fun budgetsNow(): List<Budget>
    @Query("SELECT * FROM budgets WHERE cat=:k") suspend fun budgetNow(k: String): Budget?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putGoal(g: Goal)
    @Delete suspend fun delGoal(g: Goal)
    @Query("SELECT * FROM goals") fun goals(): Flow<List<Goal>>
    @Query("SELECT * FROM goals") suspend fun goalsNow(): List<Goal>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRec(r: Recurring)
    @Delete suspend fun delRec(r: Recurring)
    @Query("SELECT * FROM recurring") fun recs(): Flow<List<Recurring>>
    @Query("SELECT * FROM recurring") suspend fun recsNow(): List<Recurring>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRule(r: Rule)
    @Query("SELECT * FROM rules") suspend fun rulesNow(): List<Rule>
}

@Database(
    entities = [Tx::class, Account::class, Budget::class, Goal::class, Recurring::class, Rule::class],
    version = 1, exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var inst: AppDb? = null
        private const val SECURE = "fintrack_secure.db"
        private const val LEGACY = "fintrack.db"

        fun get(c: Context): AppDb = inst ?: synchronized(this) { inst ?: open(c.applicationContext).also { inst = it } }

        private fun builder(app: Context, name: String, pass: String?): Builder<AppDb> {
            val b = Room.databaseBuilder(app, AppDb::class.java, name).addCallback(object : Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("INSERT INTO accounts(name,kind,initial) VALUES ('Cash','CASH',0),('Bank','BANK',0),('E-Wallet','EWALLET',0)")
                }
            })
            if (pass != null) b.openHelperFactory(SupportOpenHelperFactory(pass.toByteArray()))
            return b
        }

        /** Opens the SQLCipher-encrypted DB; copies data from the old plaintext DB once, then deletes it. */
        private fun open(app: Context): AppDb {
            System.loadLibrary("sqlcipher")
            val secure = builder(app, SECURE, Vault.dbPassphrase(app)).build()
            if (!app.getDatabasePath(LEGACY).exists()) return secure
            return if (migrate(app, secure)) secure else {
                android.util.Log.w("AppDb", "encryption migration failed; using legacy DB until next launch")
                secure.close()
                builder(app, LEGACY, null).build()
            }
        }

        private fun migrate(app: Context, secure: AppDb): Boolean = try {
            runBlocking(Dispatchers.IO) {
                val old = builder(app, LEGACY, null).build()
                try {
                    val o = old.dao(); val n = secure.dao()
                    val tx = o.txsNow(); val acc = o.accountsNow(); val bud = o.budgetsNow()
                    val goals = o.goalsNow(); val recs = o.recsNow(); val rules = o.rulesNow()
                    secure.withTransaction {
                        n.clearTx(); n.clearAccounts(); n.clearBudgets(); n.clearGoals(); n.clearRecs(); n.clearRules()
                        acc.forEach { n.putAcc(it) }; tx.forEach { n.putTx(it) }; bud.forEach { n.putBudget(it) }
                        goals.forEach { n.putGoal(it) }; recs.forEach { n.putRec(it) }; rules.forEach { n.putRule(it) }
                    }
                    val ok = n.txsNow().size == tx.size && n.accountsNow().size == acc.size
                    old.close()
                    if (ok) app.deleteDatabase(LEGACY)
                    ok
                } finally { if (old.isOpen) old.close() }
            }
        } catch (e: Exception) { android.util.Log.w("AppDb", "migrate failed", e); false }
    }
}
