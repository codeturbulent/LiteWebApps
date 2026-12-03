package com.litewebapps.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * File-backed JSON repository for saved web apps, avoiding heavy database dependencies.
 */
class WebAppRepository(private val context: Context) {
    private val appContext: Context = context.applicationContext

    private val storageFile: File
        get() = File(appContext.filesDir, FILE_NAME)

    fun version(): Long = synchronized(lock) { cacheVersion }

    fun getAll(): List<WebAppItem> = synchronized(lock) {
        cachedItems?.let { return it }
        val loaded = readFromDisk()
        cachedItems = loaded
        loaded
    }

    fun getById(id: String): WebAppItem? = getAll().firstOrNull { it.id == id }

    fun save(item: WebAppItem) = synchronized(lock) {
        val items = getAll().toMutableList()
        val index = items.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            items[index] = item
        } else {
            items.add(0, item)
        }
        commitItems(items)
    }

    fun delete(id: String) = synchronized(lock) {
        val items = getAll().filterNot { it.id == id }
        commitItems(items)
    }

    fun saveOrder(orderedIds: List<String>) = synchronized(lock) {
        val byId = getAll().associateBy { it.id }.toMutableMap()
        val reordered = mutableListOf<WebAppItem>()
        for (id in orderedIds) {
            byId.remove(id)?.let { reordered.add(it) }
        }
        reordered.addAll(byId.values)
        commitItems(reordered)
    }

    fun markOpened(id: String) = synchronized(lock) {
        val items = getAll().toMutableList()
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) {
            items[index] = items[index].copy(lastOpenedAt = System.currentTimeMillis())
            commitItems(items)
        }
    }

    fun exportBackupJson(): String = synchronized(lock) {
        val root = JSONObject()
        val appsArray = JSONArray()
        getAll().forEach { appsArray.put(it.toJson()) }
        root.put("version", 1)
        root.put("apps", appsArray)
        root.toString(2)
    }

    fun importBackupJson(rawJson: String): Int = synchronized(lock) {
        val existing = getAll().toMutableList()
        val existingIds = existing.map { it.id }.toMutableSet()
        val appsArray = when {
            rawJson.trimStart().startsWith("[") -> JSONArray(rawJson)
            else -> JSONObject(rawJson).optJSONArray("apps") ?: JSONArray()
        }
        var imported = 0
        for (i in 0 until appsArray.length()) {
            val obj = appsArray.optJSONObject(i) ?: continue
            val item = WebAppItem.fromJson(obj)
            val resolved = if (existingIds.contains(item.id)) {
                val newId = java.util.UUID.randomUUID().toString()
                item.copy(id = newId, profileName = "app_$newId")
            } else {
                item
            }
            existingIds.add(resolved.id)
            existing.add(resolved)
            imported++
        }
        commitItems(existing)
        imported
    }

    private fun readFromDisk(): List<WebAppItem> {
        val file = storageFile
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(WebAppItem.fromJson(obj))
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun commitItems(items: List<WebAppItem>) {
        val snapshot = items.toList()
        cachedItems = snapshot
        cacheVersion++
        ioExecutor.execute {
            synchronized(ioLock) {
                writeAll(snapshot)
            }
        }
    }

    private fun writeAll(items: List<WebAppItem>) {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        val payload = array.toString()
        val tmp = File(appContext.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(payload)
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(payload)
            tmp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "webapps.json"
        private val lock = Any()
        private val ioLock = Any()
        private val ioExecutor = Executors.newSingleThreadExecutor()
        @Volatile
        private var cachedItems: List<WebAppItem>? = null
        private var cacheVersion: Long = 0L
    }
}
