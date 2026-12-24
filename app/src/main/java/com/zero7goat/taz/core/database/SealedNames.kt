package com.zero7goat.taz.core.database

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Dao
import androidx.room.Query
import com.zero7goat.taz.core.security.SealedText
import com.zero7goat.taz.core.tags.ItemTagRow
import com.zero7goat.taz.core.tags.TagDao
import com.zero7goat.taz.core.tags.TagEntity
import com.zero7goat.taz.core.tags.TagUsageRow
import com.zero7goat.taz.features.files.data.FileDao
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.data.FileNameRow
import com.zero7goat.taz.features.passkeys.PasskeyDao
import com.zero7goat.taz.features.passkeys.PasskeyEntity
import com.zero7goat.taz.features.passwords.data.CategoryDao
import com.zero7goat.taz.features.passwords.data.CategoryEntity
import com.zero7goat.taz.features.passwords.data.CredentialDao
import com.zero7goat.taz.features.passwords.data.CredentialEntity
import com.zero7goat.taz.features.passwords.data.CredentialListRow
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Names, websites and tags are encrypted in the database since TAZ 3.0, with the same vault key as
 * notes. The classes below are the tables as the rest of TAZ sees them: text is encrypted on the
 * way in and decrypted on the way out. Because encrypted text can't be sorted or compared by the
 * database, that happens here. Only [NameSealer] uses the stored rows directly.
 */
class SealedNames(private val text: VaultText) {
    private class Opened(val stored: String, val plain: String)

    /** Lists are read again after every change; only what changed is decrypted again. */
    private val cache = ConcurrentHashMap<String, Opened>()

    suspend fun key() = text.current()

    suspend fun open(stored: String, aad: String): String {
        if (!SealedText.isSealed(stored)) return stored
        cache[aad]?.let { if (it.stored == stored) return it.plain }
        val plain = text.open(stored, aad) ?: return UNREADABLE
        cache[aad] = Opened(stored, plain)
        return plain
    }

    fun seal(plain: String, key: VaultText.Key, aad: String): String = text.seal(plain, key, aad)

    /** Like [seal], but text that could not be read is written back as it was, never replaced by the notice. */
    suspend fun sealOver(plain: String, key: VaultText.Key, aad: String, stored: String?): String =
        if (plain == UNREADABLE && stored != null && SealedText.isSealed(stored) && text.open(stored, aad) == null) stored
        else seal(plain, key, aad)

    companion object {
        /** Shown when a name's key is gone from this phone. */
        const val UNREADABLE = "Can't be read on this phone"

        // DO NOT CHANGE: stored names depend on this exact value.
        internal fun aad(table: String, id: String, field: String) = "taz.name.v1|$table|$id|$field"

        internal val byName: Comparator<String> = String.CASE_INSENSITIVE_ORDER.then(naturalOrder())
    }
}

private fun <T, R> Flow<T>.opened(block: suspend (T) -> R): Flow<R> = map { block(it) }.flowOn(Dispatchers.Default)

private suspend fun <T> work(block: suspend () -> T): T = withContext(Dispatchers.Default) { block() }

class SealedFolderDao(private val raw: FolderDao, private val names: SealedNames) : FolderDao by raw {
    private fun aad(id: String) = SealedNames.aad("folders", id, "name")

    private suspend fun open(rows: List<FolderEntity>) =
        rows.map { it.copy(name = names.open(it.name, aad(it.id))) }.sortedWith(compareBy(SealedNames.byName) { it.name })

    private suspend fun seal(folder: FolderEntity): FolderEntity {
        val stored = raw.getAll().firstOrNull { it.id == folder.id }?.name
        return folder.copy(name = names.sealOver(folder.name, names.key(), aad(folder.id), stored))
    }

    override fun observeByModule(module: String) = raw.observeByModule(module).opened { open(it) }
    override suspend fun getByModule(module: String) = work { open(raw.getByModule(module)) }
    override fun observeAll() = raw.observeAll().opened { open(it) }
    override suspend fun getAll() = work { open(raw.getAll()) }
    override suspend fun upsert(folder: FolderEntity) = raw.upsert(seal(folder))
    override suspend fun update(folder: FolderEntity) = raw.update(seal(folder))

    override suspend fun undoDelete(deleted: DeletedFolder) = raw.undoDelete(
        DeletedFolder(seal(deleted.folder), deleted.subfolders, deleted.notes, deleted.credentials, deleted.files)
    )

    override suspend fun insertAll(folders: List<FolderEntity>) {
        if (folders.isEmpty()) return
        val key = names.key()
        raw.insertAll(folders.map { it.copy(name = names.seal(it.name, key, aad(it.id))) })
    }
}

class SealedCredentialDao(private val raw: CredentialDao, private val names: SealedNames) : CredentialDao by raw {
    private fun aad(id: String, field: String) = SealedNames.aad("credentials", id, field)

    private suspend fun open(row: CredentialEntity) = row.copy(
        serviceName = names.open(row.serviceName, aad(row.id, "name")),
        websiteUrl = names.open(row.websiteUrl, aad(row.id, "url")),
        domain = names.open(row.domain, aad(row.id, "domain"))
    )

    private suspend fun open(row: CredentialListRow) = row.copy(
        serviceName = names.open(row.serviceName, aad(row.id, "name")),
        websiteUrl = names.open(row.websiteUrl, aad(row.id, "url")),
        domain = names.open(row.domain, aad(row.id, "domain"))
    )

    override suspend fun upsert(entity: CredentialEntity) {
        val stored = raw.getById(entity.id)
        val key = names.key()
        raw.upsert(
            entity.copy(
                serviceName = names.sealOver(entity.serviceName, key, aad(entity.id, "name"), stored?.serviceName),
                websiteUrl = names.sealOver(entity.websiteUrl, key, aad(entity.id, "url"), stored?.websiteUrl),
                domain = names.sealOver(entity.domain, key, aad(entity.id, "domain"), stored?.domain)
            )
        )
    }

    override suspend fun insertAll(entities: List<CredentialEntity>) {
        if (entities.isEmpty()) return
        val key = names.key()
        raw.insertAll(
            entities.map {
                it.copy(
                    serviceName = names.seal(it.serviceName, key, aad(it.id, "name")),
                    websiteUrl = names.seal(it.websiteUrl, key, aad(it.id, "url")),
                    domain = names.seal(it.domain, key, aad(it.id, "domain"))
                )
            }
        )
    }

    override suspend fun setName(id: String, name: String, updatedAt: Long) =
        raw.setName(id, names.sealOver(name, names.key(), aad(id, "name"), raw.getById(id)?.serviceName), updatedAt)

    override suspend fun getById(id: String) = raw.getById(id)?.let { open(it) }

    override fun observeListRows() = raw.observeListRows().opened { rows ->
        rows.map { open(it) }.sortedWith(compareBy(SealedNames.byName) { it.serviceName })
    }

    override fun observeTrash() = raw.observeTrash().opened { rows -> rows.map { it.copy(label = names.open(it.label, aad(it.id, "name"))) } }
    override suspend fun getAll() = work { raw.getAll().map { open(it) } }
    override suspend fun getAllActive() = work { raw.getAllActive().map { open(it) } }
}

class SealedFileDao(private val raw: FileDao, private val names: SealedNames) : FileDao by raw {
    private fun aad(id: String, field: String) = SealedNames.aad("files", id, field)

    internal suspend fun open(row: FileEntity) = row.copy(
        originalName = names.open(row.originalName, aad(row.id, "original")),
        displayName = names.open(row.displayName, aad(row.id, "name")),
        keywords = names.open(row.keywords, aad(row.id, "keywords")),
        description = names.open(row.description, aad(row.id, "description"))
    )

    private suspend fun open(rows: List<FileEntity>) = work { rows.map { open(it) } }

    private fun seal(file: FileEntity, key: VaultText.Key) = file.copy(
        originalName = names.seal(file.originalName, key, aad(file.id, "original")),
        displayName = names.seal(file.displayName, key, aad(file.id, "name")),
        keywords = names.seal(file.keywords, key, aad(file.id, "keywords")),
        description = names.seal(file.description, key, aad(file.id, "description"))
    )

    override suspend fun insert(file: FileEntity) = raw.insert(seal(file, names.key()))

    override suspend fun insertAll(files: List<FileEntity>) {
        if (files.isEmpty()) return
        val key = names.key()
        raw.insertAll(files.map { seal(it, key) })
    }

    override suspend fun move(id: String, folderId: String?, displayName: String) =
        raw.move(id, folderId, names.sealOver(displayName, names.key(), aad(id, "name"), raw.getById(id)?.displayName))

    override suspend fun restoreFromTrash(id: String, displayName: String) =
        raw.restoreFromTrash(id, names.sealOver(displayName, names.key(), aad(id, "name"), raw.getById(id)?.displayName))

    override suspend fun updateMetadata(id: String, displayName: String, keywords: String, description: String, updatedAt: Long) {
        val stored = raw.getById(id) ?: return
        val key = names.key()
        raw.updateMetadata(
            id,
            names.sealOver(displayName, key, aad(id, "name"), stored.displayName),
            names.sealOver(keywords, key, aad(id, "keywords"), stored.keywords),
            names.sealOver(description, key, aad(id, "description"), stored.description),
            updatedAt
        )
    }

    override fun observeAll() = raw.observeAll().opened { rows -> rows.map { open(it) }.sortedWith(compareBy(SealedNames.byName) { it.displayName }) }
    override fun observeById(id: String) = raw.observeById(id).opened { row -> row?.let { open(it) } }
    override suspend fun getById(id: String) = raw.getById(id)?.let { open(it) }
    override suspend fun namesInFolder(folderId: String?) =
        work { raw.namesInFolder(folderId).map { FileNameRow(it.id, names.open(it.displayName, aad(it.id, "name"))) } }

    override fun observeTrash() = raw.observeTrash().opened { rows -> rows.map { it.copy(label = names.open(it.label, aad(it.id, "name"))) } }
    override suspend fun getAllForStorage() = open(raw.getAllForStorage())
    override suspend fun unencrypted() = open(raw.unencrypted())
    override suspend fun withExpiry() = open(raw.withExpiry())
    override suspend fun getAll() = open(raw.getAll())
    override suspend fun getAllActive() = open(raw.getAllActive())
}

class SealedAttachmentDao(private val raw: AttachmentDao, private val files: SealedFileDao) : AttachmentDao by raw {
    override fun observeFiles(itemType: String, itemId: String) = raw.observeFiles(itemType, itemId).opened { rows -> rows.map { files.open(it) } }
}

class SealedTagDao(private val raw: TagDao, private val names: SealedNames) : TagDao by raw {
    private fun aad(id: String, field: String) = SealedNames.aad("tags", id, field)

    /** The database can't see that two encrypted names are the same, so that is checked here, one at a time. */
    private val writing = Mutex()

    private suspend fun open(tag: TagEntity) =
        tag.copy(name = names.open(tag.name, aad(tag.id, "name")), normalizedName = names.open(tag.normalizedName, aad(tag.id, "key")))

    private suspend fun open(row: ItemTagRow) = row.copy(name = names.open(row.name, aad(row.tagId, "name")))

    private suspend fun openLinks(rows: List<ItemTagRow>) = rows.map { open(it) }.sortedWith(compareBy(SealedNames.byName) { it.name })

    private fun seal(tag: TagEntity, key: VaultText.Key) =
        tag.copy(name = names.seal(tag.name, key, aad(tag.id, "name")), normalizedName = names.seal(tag.normalizedName, key, aad(tag.id, "key")))

    private fun taken(): Nothing = throw SQLiteConstraintException("A tag with this name exists")

    override fun observeWithUsage() = raw.observeWithUsage().opened { rows ->
        rows.map { TagUsageRow(it.id, names.open(it.name, aad(it.id, "name")), names.open(it.normalizedName, aad(it.id, "key")), it.createdAt, it.usage) }
            .sortedWith(compareBy(SealedNames.byName) { it.name })
    }

    override fun observeAll() = raw.observeAll().opened { rows -> rows.map { open(it) }.sortedWith(compareBy(SealedNames.byName) { it.name }) }
    override suspend fun findByNormalizedName(normalizedName: String) = getAll().firstOrNull { it.normalizedName == normalizedName }
    override suspend fun getById(id: String) = raw.getById(id)?.let { open(it) }
    override suspend fun getAll() = work { raw.getAll().map { open(it) } }

    override suspend fun insert(tag: TagEntity) = writing.withLock {
        if (findByNormalizedName(tag.normalizedName) != null) taken()
        raw.insert(seal(tag, names.key()))
    }

    override suspend fun insertAll(tags: List<TagEntity>) {
        if (tags.isEmpty()) return
        if (tags.distinctBy { it.normalizedName }.size != tags.size) taken()
        val key = names.key()
        raw.insertAll(tags.map { seal(it, key) })
    }

    override suspend fun rename(id: String, name: String, normalizedName: String) = writing.withLock {
        if (findByNormalizedName(normalizedName)?.let { it.id != id } == true) taken()
        val key = names.key()
        raw.rename(id, names.seal(name, key, aad(id, "name")), names.seal(normalizedName, key, aad(id, "key")))
    }

    override fun observeLinks() = raw.observeLinks().opened { openLinks(it) }
    override fun observeLinks(itemType: String) = raw.observeLinks(itemType).opened { openLinks(it) }
    override fun observeItem(itemType: String, itemId: String) = raw.observeItem(itemType, itemId).opened { openLinks(it) }
}

class SealedCategoryDao(private val raw: CategoryDao, private val names: SealedNames) : CategoryDao by raw {
    private fun aad(id: String, field: String) = SealedNames.aad("credential_categories", id, field)

    private suspend fun open(row: CategoryEntity) =
        row.copy(name = names.open(row.name, aad(row.id, "name")), fieldsJson = names.open(row.fieldsJson, aad(row.id, "fields")))

    override fun observeAll() = raw.observeAll().opened { rows -> rows.map { open(it) }.sortedWith(compareBy(SealedNames.byName) { it.name }) }
    override suspend fun getAll() = work { raw.getAll().map { open(it) } }

    override suspend fun upsert(category: CategoryEntity) {
        val stored = raw.getAll().firstOrNull { it.id == category.id }
        val key = names.key()
        raw.upsert(
            category.copy(
                name = names.sealOver(category.name, key, aad(category.id, "name"), stored?.name),
                fieldsJson = names.sealOver(category.fieldsJson, key, aad(category.id, "fields"), stored?.fieldsJson)
            )
        )
    }

    override suspend fun insertAll(categories: List<CategoryEntity>) {
        if (categories.isEmpty()) return
        val key = names.key()
        raw.insertAll(
            categories.map { it.copy(name = names.seal(it.name, key, aad(it.id, "name")), fieldsJson = names.seal(it.fieldsJson, key, aad(it.id, "fields"))) }
        )
    }
}

class SealedPasskeyDao(private val raw: PasskeyDao, private val names: SealedNames) : PasskeyDao by raw {
    private fun aad(id: String, field: String) = SealedNames.aad("passkeys", id, field)

    private suspend fun open(row: PasskeyEntity) = row.copy(
        rpId = names.open(row.rpId, aad(row.id, "site")),
        userName = names.open(row.userName, aad(row.id, "user")),
        userDisplayName = names.open(row.userDisplayName, aad(row.id, "display"))
    )

    override suspend fun upsert(passkey: PasskeyEntity) {
        val key = names.key()
        val stored = raw.getAll().firstOrNull { it.id == passkey.id }
        raw.upsert(
            passkey.copy(
                rpId = names.sealOver(passkey.rpId, key, aad(passkey.id, "site"), stored?.rpId),
                userName = names.sealOver(passkey.userName, key, aad(passkey.id, "user"), stored?.userName),
                userDisplayName = names.sealOver(passkey.userDisplayName, key, aad(passkey.id, "display"), stored?.userDisplayName)
            )
        )
    }

    override suspend fun forRp(rpId: String) = getAll().filter { it.rpId == rpId }.sortedByDescending { it.lastUsedAt }
    override suspend fun byCredentialId(credentialId: String) = raw.byCredentialId(credentialId)?.let { open(it) }
    override fun observeAll() = raw.observeAll().opened { rows -> rows.map { open(it) }.sortedWith(compareBy(SealedNames.byName) { it.rpId }) }
    override suspend fun getAll() = work { raw.getAll().map { open(it) } }
}

/** Writes names back while they are encrypted for the first time ([NameSealer]). Nothing else changes, also not edit times. */
@Dao
interface NameSealingDao {
    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun folder(id: String, name: String)

    @Query("UPDATE credentials SET serviceName = :name, websiteUrl = :url, domain = :domain WHERE id = :id")
    suspend fun credential(id: String, name: String, url: String, domain: String)

    @Query("UPDATE files SET originalName = :original, displayName = :name, keywords = :keywords, description = :description WHERE id = :id")
    suspend fun file(id: String, original: String, name: String, keywords: String, description: String)

    @Query("UPDATE tags SET name = :name, normalizedName = :key WHERE id = :id")
    suspend fun tag(id: String, name: String, key: String)

    @Query("UPDATE credential_categories SET name = :name, fieldsJson = :fields WHERE id = :id")
    suspend fun category(id: String, name: String, fields: String)

    @Query("UPDATE passkeys SET rpId = :site, userName = :user, userDisplayName = :display WHERE id = :id")
    suspend fun passkey(id: String, site: String, user: String, display: String)
}
