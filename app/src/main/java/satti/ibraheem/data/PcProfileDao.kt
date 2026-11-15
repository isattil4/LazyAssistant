package satti.ibraheem.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PcProfileDao {
    @Query("SELECT * FROM pc_profiles ORDER BY isDefault DESC, id ASC")
    fun getAllProfiles(): Flow<List<PcProfileEntity>>

    @Query("SELECT * FROM pc_profiles WHERE id = :id LIMIT 1")
    suspend fun getProfileById(id: Long): PcProfileEntity?

    @Query("SELECT * FROM pc_profiles WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultProfile(): PcProfileEntity?

    @Query("SELECT * FROM pc_profiles ORDER BY isDefault DESC, id ASC LIMIT 1")
    suspend fun getFirstProfile(): PcProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: PcProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: PcProfileEntity)

    @Delete
    suspend fun deleteProfile(profile: PcProfileEntity)

    @Query("UPDATE pc_profiles SET isDefault = 0")
    suspend fun clearDefaultFlags()

    @Query("UPDATE pc_profiles SET isDefault = 1 WHERE id = :id")
    suspend fun setDefaultProfile(id: Long)

    @Query("SELECT COUNT(*) FROM pc_profiles")
    suspend fun getCount(): Int

    @Query("DELETE FROM pc_profiles")
    suspend fun deleteAllProfiles()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(profiles: List<PcProfileEntity>)
}
