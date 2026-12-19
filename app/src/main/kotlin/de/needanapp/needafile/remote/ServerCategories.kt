package de.needanapp.needafile.remote

import android.content.Context
import de.needanapp.needafile.settings.config
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A category the servers can be sorted into on the servers page; the user names it freely. */
data class ServerCategory(val id: String, val name: String)

/** What [de.needanapp.needafile.settings.Config.openServerCategory] holds while the servers without a category are open. */
const val UNSORTED_SERVERS = "-"

/** The longest name a category can have. */
const val MAX_CATEGORY_NAME = 60

/**
 * Loads and saves the [ServerCategory]s, in the order they are shown, as JSON in the app config. The servers name
 * their category by its id ([RemoteServer.category]).
 */
object ServerCategoriesStore {
    fun getCategories(context: Context): List<ServerCategory> = parse(context.config.serverCategoriesJson)

    /** Adds a category named [name] at the end and returns it. */
    fun add(context: Context, name: String): ServerCategory {
        val category = ServerCategory(UUID.randomUUID().toString(), clean(name))
        save(context, getCategories(context) + category)
        return category
    }

    fun rename(context: Context, id: String, name: String) {
        save(context, getCategories(context).map { if (it.id == id) it.copy(name = clean(name)) else it })
    }

    /** Moves the category [id] one place up ([by] -1) or down ([by] 1). */
    fun move(context: Context, id: String, by: Int) {
        val categories = getCategories(context).toMutableList()
        val from = categories.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in categories.indices) return
        categories.add(to, categories.removeAt(from))
        save(context, categories)
    }

    /** Deletes the category [id]; its servers stay and then have none. */
    fun delete(context: Context, id: String) {
        RemoteServersStore.clearCategory(context, id)
        save(context, getCategories(context).filterNot { it.id == id })
        if (context.config.openServerCategory == id) context.config.openServerCategory = ""
    }

    /** Whether another category than [exceptId] is called [name] already, regardless of case. */
    fun isTaken(context: Context, name: String, exceptId: String? = null) =
        getCategories(context).any { it.id != exceptId && it.name.equals(clean(name), ignoreCase = true) }

    /** The categories for a backup (see [importAll]). */
    fun exportAll(context: Context): JSONArray = toJson(getCategories(context))

    /** Replaces all categories by those of a backup made by [exportAll]; a backup from before categories has none. */
    fun importAll(context: Context, categories: JSONArray?) {
        save(context, parse(categories?.toString() ?: "[]"))
        context.config.openServerCategory = ""
    }

    private fun save(context: Context, categories: List<ServerCategory>) {
        context.config.serverCategoriesJson = toJson(categories).toString()
    }

    private fun clean(name: String) = name.trim().take(MAX_CATEGORY_NAME)

    private fun parse(json: String): List<ServerCategory> {
        val result = ArrayList<ServerCategory>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString(ID)
                val name = clean(o.optString(NAME))
                // one of each, with a name; an id that could be taken for "the servers without one" can't be one
                if (id.isNotEmpty() && id != UNSORTED_SERVERS && name.isNotEmpty() && result.none { it.id == id }) result += ServerCategory(id, name)
            }
        } catch (e: Exception) {
            // corrupt -> what was read so far
        }
        return result
    }

    private fun toJson(categories: List<ServerCategory>) = JSONArray().apply {
        categories.forEach { put(JSONObject().put(ID, it.id).put(NAME, it.name)) }
    }

    private const val ID = "id"
    private const val NAME = "name"
}
