package com.zero7goat.taz.core.database

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Runs the real version 9 to 10 migration SQL (TAZ 2.5: folder and login looks, attachments)
 * against an in-memory SQLite database built from the exported version 9 schema and synthetic
 * data. Proves folders, logins and files keep their values, everything starts with the default
 * look and no attachments, and the result matches what Room expects for version 10.
 */
class Migration10Test {

    private lateinit var db: Connection

    @Before
    fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
        createSchema(9)
        db.createStatement().use { s ->
            s.execute("INSERT INTO folders (id, module, name, parentId, createdAt, isLocked) VALUES ('f1', 'PASSWORDS', 'Bank', NULL, 1000, 1)")
            s.execute(
                "INSERT INTO credentials (id, folderId, serviceName, websiteUrl, domain, usernameCipher, passwordCipher, noteCipher, " +
                    "isFavorite, createdAt, updatedAt, deletedAt, category, fieldsCipher, historyCipher, isLocked) " +
                    "VALUES ('c1', 'f1', 'Example', 'https://example.com', 'example.com', x'01', x'02', x'03', 1, 10, 20, NULL, 'login', NULL, NULL, 0)"
            )
            s.execute(
                "INSERT INTO files (id, folderId, originalName, displayName, mimeType, sizeBytes, storedPath, keywords, description, " +
                    "isFavorite, createdAt, updatedAt, deletedAt, isLocked, encryption) " +
                    "VALUES ('d1', NULL, 'scan.pdf', 'Scan', 'application/pdf', 1234, 'files/d1', '', '', 0, 30, 40, NULL, 0, 1)"
            )
        }
    }

    @After
    fun tearDown() = db.close()

    private fun migrate() = TazMigrations.MIGRATION_9_10_SQL.forEach { sql -> db.createStatement().use { it.execute(sql) } }

    @Test
    fun existingRowsKeepTheirValuesAndGetTheDefaultLook() {
        val before = rows("SELECT id, folderId, serviceName, isFavorite, isLocked, quote(usernameCipher) FROM credentials") +
            rows("SELECT id, name, isLocked FROM folders") + rows("SELECT id, displayName, sizeBytes, encryption FROM files")
        migrate()
        val after = rows("SELECT id, folderId, serviceName, isFavorite, isLocked, quote(usernameCipher) FROM credentials") +
            rows("SELECT id, name, isLocked FROM folders") + rows("SELECT id, displayName, sizeBytes, encryption FROM files")
        assertEquals(before, after)
        assertEquals(1, count("SELECT COUNT(*) FROM folders WHERE icon IS NULL AND color = 0"))
        assertEquals(1, count("SELECT COUNT(*) FROM credentials WHERE icon IS NULL AND color = 0"))
        assertEquals(0, count("SELECT COUNT(*) FROM attachments"))
    }

    @Test
    fun deletingAFileForGoodRemovesItsAttachments() {
        migrate()
        db.createStatement().use { s ->
            s.execute("INSERT INTO attachments (itemType, itemId, fileId, createdAt) VALUES ('LOGIN', 'c1', 'd1', 50)")
            assertEquals(1, count("SELECT COUNT(*) FROM attachments"))
            s.execute("DELETE FROM files WHERE id = 'd1'")
        }
        assertEquals(0, count("SELECT COUNT(*) FROM attachments"))
    }

    @Test
    fun tablesAndIndicesMatchTheExportedVersion10Schema() {
        migrate()
        val entities = loadSchema(10).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            val expected = mutableMapOf<String, Pair<String, Boolean>>()
            val fields = entity.getJSONArray("fields")
            for (j in 0 until fields.length()) {
                val f = fields.getJSONObject(j)
                expected[f.getString("columnName")] = f.getString("affinity") to f.optBoolean("notNull", false)
            }
            val actual = mutableMapOf<String, Pair<String, Boolean>>()
            db.createStatement().use { s ->
                s.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                    while (rs.next()) actual[rs.getString("name")] = rs.getString("type") to (rs.getInt("notnull") == 1)
                }
            }
            assertEquals("columns of $table", expected, actual)
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                val name = indices.getJSONObject(j).getString("name")
                assertEquals("index $name", 1, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = '$name'"))
            }
        }
    }

    @Test
    fun migrationOnlyAddsColumnsAndANewTable() {
        assertTrue(TazMigrations.MIGRATION_9_10_SQL.all {
            (it.startsWith("ALTER TABLE") && it.contains("ADD COLUMN")) || it.startsWith("CREATE TABLE IF NOT EXISTS `attachments`") ||
                it.startsWith("CREATE INDEX IF NOT EXISTS `index_attachments_")
        })
    }

    // ---------- helpers ----------

    private fun loadSchema(version: Int): JSONObject {
        val file = File("schemas/com.zero7goat.taz.core.database.TazDatabase/$version.json")
        assertTrue("Room has not exported ${file.path}; build the project once", file.isFile)
        return JSONObject(file.readText())
    }

    private fun createSchema(version: Int) {
        val entities = loadSchema(version).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.createStatement().use { it.execute(entity.getString("createSql").replace("\${TABLE_NAME}", table)) }
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                db.createStatement().use { it.execute(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table)) }
            }
        }
    }

    private fun count(sql: String): Int = db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getInt(1) } }

    private fun rows(sql: String): List<String> = db.createStatement().use { s ->
        s.executeQuery(sql).use { rs ->
            val n = rs.metaData.columnCount
            val out = ArrayList<String>()
            while (rs.next()) out += (1..n).joinToString("|") { rs.getString(it) ?: "NULL" }
            out
        }
    }
}
