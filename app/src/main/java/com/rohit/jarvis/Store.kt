package com.rohit.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Note(val id: Long, val text: String, val time: Long)
data class Expense(val id: Long, val amount: Double, val what: String, val time: Long)

/** Notes, named lists (shopping, to-do …) and expenses. Stored privately on the phone. */
object Store {
    // ---------------------------------------------------------------- notes
    fun notes(ctx: Context): List<Note> {
        val a = try { JSONArray(Prefs(ctx).notesJson) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).map { val o = a.getJSONObject(it); Note(o.getLong("id"), o.getString("t"), o.getLong("time")) }
            .sortedByDescending { it.time }
    }

    private fun saveNotes(ctx: Context, l: List<Note>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("id", it.id).put("t", it.text).put("time", it.time)) }
        Prefs(ctx).notesJson = a.toString()
    }

    fun addNote(ctx: Context, text: String) {
        val now = System.currentTimeMillis()
        saveNotes(ctx, notes(ctx) + Note(now, text.trim(), now))
    }

    fun deleteNote(ctx: Context, id: Long) = saveNotes(ctx, notes(ctx).filter { it.id != id })

    // ---------------------------------------------------------------- lists
    fun lists(ctx: Context): Map<String, List<String>> {
        val o = try { JSONObject(Prefs(ctx).listsJson) } catch (_: Exception) { JSONObject() }
        val m = LinkedHashMap<String, List<String>>()
        o.keys().forEach { k ->
            val a = o.getJSONArray(k)
            m[k] = (0 until a.length()).map { a.getString(it) }
        }
        return m
    }

    private fun saveLists(ctx: Context, m: Map<String, List<String>>) {
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        Prefs(ctx).listsJson = o.toString()
    }

    /** "shopping", "grocery" -> "shopping" ; "todo", "to-do", "task" -> "todo" */
    fun listName(raw: String): String {
        val r = raw.lowercase(Locale.ROOT).trim().removeSuffix(" list").removePrefix("my ").removePrefix("the ").trim()
        return when {
            r.isEmpty() || r.contains("to-do") || r.contains("todo") || r.contains("to do") || r.contains("task") -> "todo"
            r.contains("shop") || r.contains("grocer") || r.contains("buy") -> "shopping"
            else -> r
        }
    }

    fun addToList(ctx: Context, list: String, item: String) {
        val m = LinkedHashMap(lists(ctx))
        m[list] = (m[list] ?: emptyList()) + item.trim()
        saveLists(ctx, m)
    }

    fun removeFromList(ctx: Context, list: String, item: String): Boolean {
        val m = LinkedHashMap(lists(ctx))
        val cur = m[list] ?: return false
        val hit = cur.firstOrNull { it.equals(item.trim(), true) } ?: cur.firstOrNull { it.contains(item.trim(), true) } ?: return false
        m[list] = cur - hit
        saveLists(ctx, m)
        return true
    }

    fun removeIndex(ctx: Context, list: String, index: Int) {
        val m = LinkedHashMap(lists(ctx))
        val cur = m[list] ?: return
        if (index in cur.indices) { m[list] = cur.filterIndexed { i, _ -> i != index }; saveLists(ctx, m) }
    }

    fun clearList(ctx: Context, list: String) {
        val m = LinkedHashMap(lists(ctx)); m.remove(list); saveLists(ctx, m)
    }

    // ------------------------------------------------------------- expenses
    fun expenses(ctx: Context): List<Expense> {
        val a = try { JSONArray(Prefs(ctx).expensesJson) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).map {
            val o = a.getJSONObject(it); Expense(o.getLong("id"), o.getDouble("a"), o.getString("w"), o.getLong("time"))
        }.sortedByDescending { it.time }
    }

    private fun saveExpenses(ctx: Context, l: List<Expense>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("id", it.id).put("a", it.amount).put("w", it.what).put("time", it.time)) }
        Prefs(ctx).expensesJson = a.toString()
    }

    fun addExpense(ctx: Context, amount: Double, what: String) {
        val now = System.currentTimeMillis()
        saveExpenses(ctx, expenses(ctx) + Expense(now, amount, what.trim().ifEmpty { "misc" }, now))
    }

    fun deleteExpense(ctx: Context, id: Long) = saveExpenses(ctx, expenses(ctx).filter { it.id != id })

    private fun startOf(field: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        if (field == Calendar.MONTH) c.set(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    fun spent(ctx: Context, thisMonth: Boolean): Double {
        val from = startOf(if (thisMonth) Calendar.MONTH else Calendar.DAY_OF_MONTH)
        return expenses(ctx).filter { it.time >= from }.sumOf { it.amount }
    }

    fun money(d: Double): String = if (d % 1.0 == 0.0) d.toLong().toString() else "%.2f".format(d)

    fun fmt(t: Long): String = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH).format(Date(t))
}
