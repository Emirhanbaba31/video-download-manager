package com.vdm.mobile.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class HistoryStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val mutex = Mutex()

    private val storeDir: File
        get() = File(context.noBackupFilesDir, "store").apply { mkdirs() }

    private val libraryFile: File get() = File(storeDir, "library_v1.json")
    private val jobsFile: File get() = File(storeDir, "jobs_v1.json")

    suspend fun loadLibrary(): List<MediaItem> = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!libraryFile.exists()) return@withContext emptyList()
            runCatching {
                json.decodeFromString<List<MediaItem>>(libraryFile.readText(Charsets.UTF_8))
            }.onFailure {
                Log.w(TAG, "Failed to read library store: ${it.message}")
            }.getOrDefault(emptyList())
        }
    }

    suspend fun saveLibrary(items: List<MediaItem>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            writeAtomic(libraryFile, json.encodeToString(items))
        }
    }

    suspend fun loadJobs(): List<DownloadJob> = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!jobsFile.exists()) return@withContext emptyList()
            runCatching {
                json.decodeFromString<List<DownloadJob>>(jobsFile.readText(Charsets.UTF_8))
            }.onFailure {
                Log.w(TAG, "Failed to read jobs store: ${it.message}")
            }.getOrDefault(emptyList())
        }
    }

    suspend fun saveJobs(jobs: List<DownloadJob>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            writeAtomic(jobsFile, json.encodeToString(jobs))
        }
    }

    private fun writeAtomic(target: File, content: String) {
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            // POSIX atomic rename replaces target without an unlinked gap
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            Log.e(TAG, "Atomic write failed for ${target.name}: ${it.message}", it)
        }
    }

    companion object {
        private const val TAG = "HistoryStore"
    }
}
