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
 * Runs the real version 10 to 11 migration SQL (TAZ 2.7: text read from files, file expiry)
 * against an in-memory SQLite database built from the exported version 10 schema and synthetic
 * data. Proves files keep their values, start without an expiry date
 * and without read text, and the result matches what Room expects for version 11.
 */
class Migration11Test {

    private lateinit var db: Connection

    @Before
    fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
        createSchema(10)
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

    private fun migrate() = TazMigrations.MIGRATION_10_11_SQL.forEach { sql -> db.createStatement().use { it.execute(sql) } }

    @Test
    fun filesKeepTheirValuesAndHaveNoExpiryOrText() {
        val query = "SELECT id, displayName, sizeBytes, storedPath, isLocked, encryption, updatedAt FROM files"
        val before = rows(query)
        migrate()
        assertEquals(before, rows(query))
        assertEquals(1, count("SELECT COUNT(*) FROM files WHERE expiresAt IS NULL"))
        assertEquals(0, count("SELECT COUNT(*) FROM file_text"))
    }

    @Test
    fun deletingAFileForGoodRemovesItsText() {
        migrate()
        db.createStatement().use { s ->
            s.execute("INSERT INTO file_text (fileId, textCipher, source, readerVersion, readAt) VALUES ('d1', x'01', 'pdf', 1, 50)")
            s.execute("DELETE FROM files WHERE id = 'd1'")
        }
        assertEquals(0, count("SELECT COUNT(*) FROM file_text"))
    }

    @Test
    fun tablesAndIndicesMatchTheExportedVersion11Schema() {
        migrate()
        val entities = loadSchema(11).getJSONObject("database").getJSONArray("entities")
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
        assertTrue(TazMigrations.MIGRATION_10_11_SQL.all {
            (it.startsWith("ALTER TABLE") && it.contains("ADD COLUMN")) || it.startsWith("CREATE TABLE IF NOT EXISTS `file_text`")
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
