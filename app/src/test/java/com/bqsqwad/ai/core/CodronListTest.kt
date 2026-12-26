package com.bqsqwad.ai.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CodronListTest {
    private fun ws(name: String, t: String, folder: String, last: String, created: String) =
        JSONObject().put("name", name).put("template", t).put("folder", folder).put("lastActiveAt", last).put("createdAt", created)

    private val items = listOf(
        ws("Shop 2", "web", "Clients", "2026-01-03", "2026-01-01"),
        ws("shop 10", "web", "clients ", "2026-01-01", "2026-01-05"),
        ws("Game", "godot", "", "2026-01-02", "2026-01-02"),
    )

    @Test fun cleansFolders() {
        assertEquals("My Apps", CodronList.cleanFolder("  My \n  Apps "))
        assertEquals(listOf("Clients"), CodronList.folders(items))
    }

    @Test fun filtersAndSorts() {
        fun names(l: List<JSONObject>) = l.map { it.optString("name") }
        assertEquals(listOf("Shop 2", "Game", "shop 10"), names(CodronList.filter(items, "", null, CodronList.Sort.Recent)))
        assertEquals(listOf("Game", "Shop 2", "shop 10"), names(CodronList.filter(items, "", null, CodronList.Sort.Name)))
        assertEquals("shop 10", names(CodronList.filter(items, "", null, CodronList.Sort.Created)).first())
        assertEquals(2, CodronList.filter(items, "", "CLIENTS", CodronList.Sort.Recent).size)
        assertEquals(listOf("Game"), names(CodronList.filter(items, "", "", CodronList.Sort.Recent)))
        assertEquals(1, CodronList.filter(items, "3d game", null, CodronList.Sort.Recent) { if (it == "godot") "Godot 3D game" else it }.size)
    }
}
