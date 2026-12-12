package com.acrodraw.pdf.data.cloud

import com.acrodraw.pdf.data.db.SyncSchema
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class CloudHelpersTest {
    @Test
    fun syncOrderCoversEveryTableOnce() {
        assertEquals(SyncSchema.TABLES.toSet(), SyncTables.ORDER.toSet())
        assertEquals(SyncTables.ORDER.size, SyncTables.ORDER.toSet().size)
    }

    @Test
    fun parentsComeBeforeChildren() {
        SyncSchema.CASCADES.forEach { (parent, children) ->
            children.forEach { (child, _) ->
                assert(SyncTables.ORDER.indexOf(parent) < SyncTables.ORDER.indexOf(child)) { "$parent debe ir antes que $child" }
            }
        }
    }

    @Test
    fun compositeKeysJoinWithColon() {
        val page = JSONObject().put("documentId", "d1").put("pageIndex", 3)
        assertEquals("d1:3", SyncTables.id("pages", page))
        val pin = JSONObject().put("id", "p1")
        assertEquals("p1", SyncTables.id("pins", pin))
        val (where, args) = SyncTables.where("custom_field_values", JSONObject().put("pinId", "p").put("fieldId", "f"))
        assertEquals("`pinId` = ? AND `fieldId` = ?", where)
        assertEquals(listOf("p", "f"), args.toList())
    }

    @Test
    fun readsSessionCookieFromSetCookie() {
        val res = HttpResponse(
            200,
            mapOf("Set-Cookie" to listOf("other=1; Path=/", "__Secure-neon-auth.session_token=abc.def; Path=/; HttpOnly; Secure")),
            "{}",
        )
        assertEquals("__Secure-neon-auth.session_token=abc.def", AuthRepository.sessionCookie(res))
        assertNull(AuthRepository.sessionCookie(HttpResponse(200, emptyMap(), "{}")))
    }

    @Test
    fun readsJwtExpiry() {
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"u","exp":1765500000}""".toByteArray())
        assertEquals(1765500000L, AuthRepository.expiry("h.$payload.s"))
        assertEquals(0L, AuthRepository.expiry("basura"))
    }
}
