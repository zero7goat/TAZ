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
 * Runs the real version 8 to 9 migration SQL (TAZ 2.4, note archive) against an in-memory SQLite
 * database built from the exported version 8 schema and filled with synthetic data. Proves every
 * existing note keeps its values, nothing is archived by the migration, and the result matches
 * what Room expects for version 9.
 */
class Migration9Test {

    private lateinit var db: Connection

    @Before
    fun setUp() {
        db = DriverManager.getConnection("jdbc:sqlite::memory:")
        createSchema(8)
        db.createStatement().use { s ->
            s.execute("INSERT INTO folders (id, module, name, parentId, createdAt) VALUES ('f1', 'NOTES', 'Work', NULL, 1000)")
            s.execute(
                "INSERT INTO notes (id, folderId, title, description, body, createdAt, updatedAt, isFavorite, isPinned, colorIndex, deletedAt, isLocked, remindAt) " +
                    "VALUES ('n1', NULL, 'Shopping', 'Desc', '- [ ] milk', 2000, 3000, 1, 1, 2, NULL, 1, 9000)"
            )
            s.execute(
                "INSERT INTO notes (id, folderId, title, description, body, createdAt, updatedAt, isFavorite, isPinned, colorIndex, deletedAt, isLocked, remindAt) " +
                    "VALUES ('n2', NULL, 'Old', '', 'In the trash', 100, 200, 0, 0, 0, 5000, 0, NULL)"
            )
        }
    }

    @After
    fun tearDown() = db.close()

    private fun migrate() = TazMigrations.MIGRATION_8_9_SQL.forEach { sql -> db.createStatement().use { it.execute(sql) } }

    @Test
    fun everyNoteKeepsItsValuesAndNoneIsArchived() {
        val before = snapshot()
        migrate()
        assertEquals(before, snapshot())
        assertEquals(2, count("SELECT COUNT(*) FROM notes WHERE archivedAt IS NULL"))
        assertEquals(1, count("SELECT COUNT(*) FROM folders WHERE isLocked = 0 AND name = 'Work'"))
    }

    @Test
    fun tablesMatchTheExportedVersion9Schema() {
        migrate()
        val entities = loadSchema(9).getJSONObject("database").getJSONArray("entities")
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
        }
    }

    @Test
    fun migrationOnlyAddsAColumn() {
        assertTrue(TazMigrations.MIGRATION_8_9_SQL.all { it.startsWith("ALTER TABLE") && it.contains("ADD COLUMN") })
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

    private val noteColumns = listOf(
        "id", "folderId", "title", "description", "body", "createdAt", "updatedAt", "isFavorite", "isPinned",
        "colorIndex", "deletedAt", "isLocked", "remindAt"
    )

    private fun snapshot(): List<String> = db.createStatement().use { s ->
        s.executeQuery("SELECT ${noteColumns.joinToString(",") { "quote(`$it`)" }} FROM notes ORDER BY id").use { rs ->
            val rows = ArrayList<String>()
            while (rs.next()) rows += (1..noteColumns.size).joinToString("|") { rs.getString(it) ?: "NULL" }
            rows
        }
    }
}
