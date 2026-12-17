package com.zero7goat.taz.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "folders",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["parentId"]),
        Index(value = ["module"])
    ]
)
data class FolderEntity(
    @PrimaryKey val id: String,
    val module: String,
    val name: String,
    val parentId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Asks for the passcode before the folder opens; its contents stay out of searches until then. */
    @ColumnInfo(defaultValue = "0")
    val isLocked: Boolean = false
,
    /** TAZ 2.5. A key from [ItemLooks.icons], or null for the plain folder icon. */
    val icon: String? = null,
    /** TAZ 2.5. An index into [ItemLooks.colors]; 0 is the default look. */
    @ColumnInfo(defaultValue = "0")
    val color: Int = 0
)
