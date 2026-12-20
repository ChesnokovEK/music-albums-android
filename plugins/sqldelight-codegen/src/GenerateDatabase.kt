package ru.ches.build

import app.cash.sqldelight.core.SqlDelightCompilationUnit
import app.cash.sqldelight.core.SqlDelightDatabaseName
import app.cash.sqldelight.core.SqlDelightDatabaseProperties
import app.cash.sqldelight.core.SqlDelightEnvironment
import app.cash.sqldelight.core.SqlDelightSourceFolder
import app.cash.sqldelight.dialects.sqlite_3_18.SqliteDialect
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path

@TaskAction
fun generateDatabase(@Input sqlDir: Path, @Output outputDir: Path) {
    val source = object : SqlDelightSourceFolder {
        override val folder = sqlDir.toFile()
        override val dependency = false
    }
    val compilation = object : SqlDelightCompilationUnit {
        override val name = "main"
        override val sourceFolders = listOf(source)
        override val outputDirectoryFile = outputDir.toFile()
    }
    val database = object : SqlDelightDatabaseProperties {
        override val packageName = "ru.ches.musicalbums.app.data.local.db"
        override val compilationUnits = listOf(compilation)
        override val className = "MusicAlbumsDatabase"
        override val dependencies = emptyList<SqlDelightDatabaseName>()
        override val deriveSchemaFromMigrations = false
        override val treatNullAsUnknownForEquality = false
        override val rootDirectory = sqlDir.parent.toFile()
        override val generateAsync = false
    }

    compilation.outputDirectoryFile.listFiles().orEmpty().forEach {
        check(it.deleteRecursively()) { "Cannot remove stale SQLDelight output: $it" }
    }
    SqlDelightEnvironment(
        compilationUnit = compilation,
        properties = database,
        moduleName = "MusicAlbums",
        verifyMigrations = false,
        dialect = SqliteDialect(),
    ).use { environment ->
        when (val result = environment.generateSqlDelightFiles(::println)) {
            is SqlDelightEnvironment.CompilationStatus.Success -> Unit
            is SqlDelightEnvironment.CompilationStatus.Failure ->
                error(result.errors.joinToString("\n", prefix = "SQLDelight generation failed:\n"))
        }
    }
}
