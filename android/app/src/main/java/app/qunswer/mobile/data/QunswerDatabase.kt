package app.qunswer.mobile.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "call_history")
data class CallHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phoneNumber: String,
    val displayName: String = "",
    val startedAt: Long,
    val durationSeconds: Long = 0,
    val outcome: String,
    val audioFileName: String = "",
    val whatsappState: String = "not_configured"
)

@Dao
interface CallHistoryDao {
    @Query("SELECT * FROM call_history ORDER BY startedAt DESC")
    suspend fun all(): List<CallHistoryEntity>

    @Query("SELECT * FROM call_history ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<CallHistoryEntity>>

    @Insert
    suspend fun insert(item: CallHistoryEntity)

    @Query("DELETE FROM call_history")
    suspend fun clear()
}

@Database(entities = [CallHistoryEntity::class], version = 1, exportSchema = false)
abstract class QunswerDatabase : RoomDatabase() {
    abstract fun calls(): CallHistoryDao

    companion object {
        @Volatile private var INSTANCE: QunswerDatabase? = null
        fun get(context: Context): QunswerDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    QunswerDatabase::class.java,
                    "qunswer-local.db"
                ).build().also { INSTANCE = it }
            }
    }
}
