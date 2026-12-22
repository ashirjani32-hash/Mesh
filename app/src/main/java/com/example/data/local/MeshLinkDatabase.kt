package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        ContactEntity::class,
        CallLogEntity::class,
        StatusEntity::class,
        RelayPacketEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MeshLinkDatabase : RoomDatabase() {
    abstract fun meshLinkDao(): MeshLinkDao

    companion object {
        @Volatile
        private var INSTANCE: MeshLinkDatabase? = null

        fun getInstance(context: Context): MeshLinkDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MeshLinkDatabase::class.java,
                    "meshlink_encrypted_cache.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
