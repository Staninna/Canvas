package com.sameerasw.canvas.fork.projects

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * The fork's own database for projects and their pages. Upstream's database (one canvas, id 1)
 * is left as it is; its content is copied into a first project once (see ProjectRepository).
 *
 * Deleting is soft first ([ProjectEntity.deletedAt] / [PageEntity.deletedAt]) so a snackbar can
 * undo it; soft-deleted rows are removed for good on the next start.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorIndex: Int = 0,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val title: String,
    val position: Int,
    /** [PageContent] as JSON. */
    val contentJson: String,
    /** File name of the page's photo in PhotoStore, or null for a blank page. */
    val photoFile: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

/**
 * A project's notebook ([ProjectNotes] as JSON). Its own table, added in version 2, so the
 * migration only creates it and never touches projects or pages. Rows of deleted projects are
 * removed with them at startup.
 */
@Entity(tableName = "project_notes")
data class ProjectNotesEntity(
    @PrimaryKey val projectId: Long,
    val json: String,
    val updatedAt: Long
)

/** A row of the projects overview. */
data class ProjectSummary(
    val id: Long,
    val name: String,
    val colorIndex: Int,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val pageCount: Int,
    val coverPageId: Long?,
    val coverUpdatedAt: Long?
)

private const val COVER_ORDER = "ORDER BY (g.photoFile IS NULL), g.position, g.id LIMIT 1"

@Dao
interface ProjectDao {
    @Query(
        """
        SELECT p.id, p.name, p.colorIndex, p.pinned, p.createdAt, p.updatedAt,
            (SELECT COUNT(*) FROM pages g WHERE g.projectId = p.id AND g.deletedAt IS NULL) AS pageCount,
            (SELECT g.id FROM pages g WHERE g.projectId = p.id AND g.deletedAt IS NULL $COVER_ORDER) AS coverPageId,
            (SELECT g.updatedAt FROM pages g WHERE g.projectId = p.id AND g.deletedAt IS NULL $COVER_ORDER) AS coverUpdatedAt
        FROM projects p
        WHERE p.deletedAt IS NULL
        ORDER BY p.pinned DESC, p.updatedAt DESC
        """
    )
    fun observeProjects(): Flow<List<ProjectSummary>>

    @Query("SELECT * FROM projects WHERE id = :id AND deletedAt IS NULL")
    fun observeProject(id: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getProject(id: Long): ProjectEntity?

    @Query("SELECT * FROM projects WHERE name = :name AND deletedAt IS NULL ORDER BY id LIMIT 1")
    suspend fun findProjectByName(name: String): ProjectEntity?

    @Query("SELECT COUNT(*) FROM projects")
    suspend fun projectCount(): Int

    @Insert
    suspend fun insertProject(project: ProjectEntity): Long

    @Query("UPDATE projects SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun renameProject(id: Long, name: String, now: Long)

    @Query("UPDATE projects SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE projects SET updatedAt = :now WHERE id = :id")
    suspend fun touchProject(id: Long, now: Long)

    @Query("UPDATE projects SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setProjectDeleted(id: Long, deletedAt: Long?)

    @Query("SELECT * FROM pages WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY position, id")
    fun observePages(projectId: Long): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY position, id")
    suspend fun getPages(projectId: Long): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun getPage(id: Long): PageEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM pages WHERE projectId = :projectId")
    suspend fun maxPosition(projectId: Long): Int

    @Query("SELECT COUNT(*) FROM pages WHERE projectId = :projectId AND deletedAt IS NULL")
    suspend fun pageCount(projectId: Long): Int

    @Insert
    suspend fun insertPage(page: PageEntity): Long

    @Query("UPDATE pages SET contentJson = :json, photoFile = :photoFile, updatedAt = :now WHERE id = :id")
    suspend fun updatePageContent(id: Long, json: String, photoFile: String?, now: Long)

    @Query("UPDATE pages SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun renamePage(id: Long, title: String, now: Long)

    @Query("UPDATE pages SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    @Query("UPDATE pages SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setPageDeleted(id: Long, deletedAt: Long?)

    @Transaction
    suspend fun swapPositions(a: PageEntity, b: PageEntity) {
        setPosition(a.id, b.position)
        setPosition(b.id, a.position)
    }

    @Query("DELETE FROM pages WHERE deletedAt IS NOT NULL OR projectId IN (SELECT id FROM projects WHERE deletedAt IS NOT NULL)")
    suspend fun purgeDeletedPages()

    @Query("DELETE FROM projects WHERE deletedAt IS NOT NULL")
    suspend fun purgeDeletedProjects()

    @Query("SELECT photoFile FROM pages WHERE photoFile IS NOT NULL")
    suspend fun allPhotoFiles(): List<String>

    @Query("SELECT contentJson FROM pages")
    suspend fun allContentJson(): List<String>

    @Query("SELECT * FROM project_notes WHERE projectId = :projectId")
    fun observeNotes(projectId: Long): Flow<ProjectNotesEntity?>

    @Query("SELECT * FROM project_notes WHERE projectId = :projectId")
    suspend fun getNotes(projectId: Long): ProjectNotesEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putNotes(notes: ProjectNotesEntity)

    @Query("DELETE FROM project_notes WHERE projectId NOT IN (SELECT id FROM projects)")
    suspend fun purgeOrphanNotes()
}

@Database(entities = [ProjectEntity::class, PageEntity::class, ProjectNotesEntity::class], version = 2, exportSchema = false)
abstract class ProjectDatabase : RoomDatabase() {
    abstract fun dao(): ProjectDao

    companion object {
        @Volatile
        private var instance: ProjectDatabase? = null

        /** Version 2 adds project notebooks; nothing else changes. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `project_notes` (`projectId` INTEGER NOT NULL, " +
                        "`json` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`projectId`))"
                )
            }
        }

        fun get(context: Context): ProjectDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                ProjectDatabase::class.java,
                "canvas-fork-projects.db"
            ).addMigrations(MIGRATION_1_2).build().also { instance = it }
        }
    }
}
