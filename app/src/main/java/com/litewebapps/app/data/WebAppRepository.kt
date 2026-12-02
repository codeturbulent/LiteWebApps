package com.litewebapps.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * File-backed JSON repository for saved web apps, avoiding heavy database dependencies.
 */
class WebAppRepository(private val context: Context) {
    private val storageFile: File
        get() = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun getAll(): List<WebAppItem> {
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

    @Synchronized
    fun getById(id: String): WebAppItem? = getAll().firstOrNull { it.id == id }

    @Synchronized
    fun save(item: WebAppItem) {
        val items = getAll().toMutableList()
        val index = items.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            items[index] = item
        } else {
            items.add(0, item)
        }
        writeAll(items)
    }

    @Synchronized
    fun delete(id: String) {
        val items = getAll().filterNot { it.id == id }
        writeAll(items)
    }

    @Synchronized
    fun saveOrder(orderedIds: List<String>) {
        val byId = getAll().associateBy { it.id }.toMutableMap()
        val reordered = mutableListOf<WebAppItem>()
        for (id in orderedIds) {
            byId.remove(id)?.let { reordered.add(it) }
        }
        reordered.addAll(byId.values)
        writeAll(reordered)
    }

    @Synchronized
    fun markOpened(id: String) {
        val items = getAll().toMutableList()
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) {
            items[index] = items[index].copy(lastOpenedAt = System.currentTimeMillis())
            writeAll(items)
        }
    }

    @Synchronized
    fun exportBackupJson(): String {
        val root = JSONObject()
        val appsArray = JSONArray()
        getAll().forEach { appsArray.put(it.toJson()) }
        root.put("version", 1)
        root.put("apps", appsArray)
        return root.toString(2)
    }

    @Synchronized
    fun importBackupJson(rawJson: String): Int {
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
        writeAll(existing)
        return imported
    }

    private fun writeAll(items: List<WebAppItem>) {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(storageFile)) {
            storageFile.writeText(array.toString())
            tmp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "webapps.json"
    }
}
