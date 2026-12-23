package sleepy.haven.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import sleepy.haven.browser.data.LoginInput
import sleepy.haven.browser.data.LoginPersistence
import sleepy.haven.browser.data.LoginStore
import sleepy.haven.browser.sync.LoginRecord
import sleepy.haven.browser.sync.LoginRemote
import sleepy.haven.browser.sync.LoginSyncEngine
import sleepy.haven.browser.sync.PostOutcome
import sleepy.haven.browser.sync.RemoteLogin
import sleepy.haven.browser.sync.RemoteLogins
import sleepy.haven.browser.sync.SyncError

class LoginSyncTests {
    private class Memory : LoginPersistence {
        var text: String? = null
        override fun read() = text
        override fun write(value: String): Boolean { text = value; return true }
    }

    private class FakeRemote(
        var items: List<RemoteLogin> = emptyList(),
        var meta: String? = null,
        var outcomes: ArrayDeque<PostOutcome> = ArrayDeque(),
    ) : LoginRemote {
        val posts = mutableListOf<List<JSONObject>>()
        var reads = 0
        override fun metaGlobalPayload() = meta
        override fun readAll(): RemoteLogins {
            reads++
            return RemoteLogins(items, "100", listOf(JSONObject().put("id", "raw")))
        }
        override fun post(records: List<JSONObject>, ifUnmodifiedSince: String): PostOutcome {
            posts += records
            return outcomes.removeFirstOrNull() ?: PostOutcome.Applied
        }
    }

    private val goodMeta = """{"storageVersion":5,"engines":{"passwords":{"version":1,"syncID":"x"}}}"""
    private var now = 1_000L
    private val store = LoginStore(Memory(), clock = { now })
    private var backups = 0

    private fun engine(remote: FakeRemote, writes: Boolean = true) =
        LoginSyncEngine(remote, store, backup = { backups++ }, writesEnabled = { writes })

    private fun wire(
        id: String,
        user: String = "me",
        pw: String = "pw",
        changed: Long = 10,
        used: Long = 1,
        extra: Boolean = true,
    ): JSONObject {
        val o = JSONObject()
            .put("id", id).put("hostname", "https://example.com").put("formSubmitURL", "https://example.com")
            .put("httpRealm", JSONObject.NULL).put("username", user).put("password", pw)
            .put("usernameField", "u").put("passwordField", "p")
            .put("timeCreated", 5).put("timePasswordChanged", changed).put("timeLastUsed", 20).put("timesUsed", used)
        if (extra) o.put("futureField", "keep me")
        return o
    }

    private fun remoteLogin(id: String, o: JSONObject = wire(id)) = RemoteLogin(id, LoginRecord.fromWire(id, o))

    private fun input(user: String = "me", pw: String = "pw") =
        LoginInput("https://example.com", "https://example.com", null, user, pw, "u", "p")

    @Test fun roundTripKeepsUnknownFields() {
        val o = wire("{a}")
        val rec = LoginRecord.fromWire("{a}", o)!!
        assertEquals(LoginRecord(o).canonical(), rec.canonical())
        assertEquals("keep me", rec.raw.getString("futureField"))
    }

    @Test fun pullAddsRemoteLoginsWithoutUploading() {
        val remote = FakeRemote(listOf(remoteLogin("{a}")), goodMeta)
        val result = engine(remote).sync()
        assertEquals(1, result.pulled)
        assertTrue(remote.posts.isEmpty())
        assertEquals(1, store.logins.value.size)
    }

    @Test fun newLocalLoginIsUploadedWithWireFieldNames() {
        store.save(input())
        val remote = FakeRemote(meta = goodMeta)
        val result = engine(remote).sync()
        assertEquals(1, result.uploaded)
        val sent = remote.posts.single().single()
        assertTrue(sent.has("formSubmitURL"))
        assertEquals(1, sent.getInt("timesUsed"))
        assertEquals(1, backups)
        // Second sync: nothing left to upload, no second backup.
        remote.items = listOf(RemoteLogin(sent.getString("id"), LoginRecord.fromWire(sent.getString("id"), sent)))
        assertEquals(0, engine(remote).sync().uploaded)
        assertEquals(1, backups)
    }

    @Test fun writesOffMeansPullOnly() {
        store.save(input())
        val remote = FakeRemote(meta = goodMeta)
        val result = engine(remote, writes = false).sync()
        assertTrue(remote.posts.isEmpty())
        assertEquals(1, result.pendingWrites)
        assertEquals(0, backups)
    }

    @Test fun serverWithoutPasswordsEngineStaysReadOnly() {
        store.save(input())
        val remote = FakeRemote(meta = """{"storageVersion":5,"engines":{"bookmarks":{"version":2}}}""")
        val result = engine(remote).sync()
        assertTrue(result.writesBlockedByServer)
        assertTrue(remote.posts.isEmpty())
    }

    @Test fun newerRemotePasswordWinsAndNewerLocalWins() {
        val remote = FakeRemote(listOf(remoteLogin("{a}", wire("{a}", pw = "old", changed = 10))), goodMeta)
        engine(remote).sync()
        now = 50
        store.update("{a}", "me", "mine")
        remote.items = listOf(remoteLogin("{a}", wire("{a}", pw = "theirs", changed = 100, used = 7)))
        engine(remote).sync()
        assertEquals("theirs", store.logins.value.single().password)
        assertTrue(remote.posts.isEmpty())

        now = 500
        store.update("{a}", "me", "newest")
        remote.items = listOf(remoteLogin("{a}", wire("{a}", pw = "theirs", changed = 100, used = 7)))
        engine(remote).sync()
        val sent = remote.posts.single().single()
        assertEquals("newest", sent.getString("password"))
        assertEquals(7, sent.getInt("timesUsed"))
        assertEquals("keep me", sent.getString("futureField"))
    }

    @Test fun remoteDeletionRemovesSyncedButKeepsNewLocal() {
        val remote = FakeRemote(listOf(remoteLogin("{a}")), goodMeta)
        engine(remote).sync()
        store.save(input(user = "other"))
        remote.items = emptyList()
        engine(remote).sync()
        val left = store.logins.value
        assertEquals(1, left.size)
        assertEquals("other", left.single().username)
        assertEquals(1, remote.posts.size)
    }

    @Test fun localDeleteSendsTombstone() {
        val remote = FakeRemote(listOf(remoteLogin("{a}")), goodMeta)
        engine(remote).sync()
        store.delete("{a}")
        assertTrue(store.logins.value.isEmpty())
        engine(remote).sync()
        val sent = remote.posts.single().single()
        assertEquals("{a}", sent.getString("id"))
        assertTrue(sent.getBoolean("deleted"))
        remote.items = emptyList()
        engine(remote).sync()
        assertEquals(1, remote.posts.size)
    }

    @Test fun deleteLosesToRemoteEdit() {
        val remote = FakeRemote(listOf(remoteLogin("{a}", wire("{a}", pw = "v1"))), goodMeta)
        engine(remote).sync()
        store.delete("{a}")
        remote.items = listOf(remoteLogin("{a}", wire("{a}", pw = "v2", changed = 99)))
        engine(remote).sync()
        assertEquals("v2", store.logins.value.single().password)
        assertTrue(remote.posts.isEmpty())
    }

    @Test fun unreadableServerRecordIsNeverTouched() {
        store.save(input())
        val localId = store.logins.value.single().guid
        val remote = FakeRemote(listOf(RemoteLogin(localId, null, unreadable = true)), goodMeta)
        val result = engine(remote).sync()
        assertTrue(remote.posts.isEmpty())
        assertEquals(0, result.uploaded)
        assertEquals(1, store.logins.value.size)
    }

    @Test fun newLoginMatchingServerIdentityAdoptsServerGuid() {
        store.save(input(pw = "pw"))
        val remote = FakeRemote(listOf(remoteLogin("{server}", wire("{server}", pw = "pw"))), goodMeta)
        engine(remote).sync()
        assertEquals(listOf("{server}"), store.logins.value.map { it.guid })
        assertTrue(remote.posts.isEmpty())
    }

    @Test fun preconditionFailureRereadsThenGivesUp() {
        store.save(input())
        val remote = FakeRemote(meta = goodMeta)
        remote.outcomes.addLast(PostOutcome.PreconditionFailed("101"))
        assertEquals(1, engine(remote).sync().uploaded)
        assertEquals(2, remote.reads)

        val stubborn = FakeRemote(meta = goodMeta)
        repeat(3) { stubborn.outcomes.addLast(PostOutcome.PreconditionFailed("1")) }
        store.save(input(user = "second"))
        try {
            engine(stubborn).sync()
            fail("expected a conflict")
        } catch (e: SyncError.Conflict) {
            assertEquals(3, stubborn.reads)
        }
    }

    @Test fun signOutKeepsLoginsAndForgetsServer() {
        val remote = FakeRemote(listOf(remoteLogin("{a}")), goodMeta)
        engine(remote).sync()
        store.clearSyncState()
        assertEquals(1, store.logins.value.size)
        assertNotNull(store.forOrigin("https://EXAMPLE.com:443").singleOrNull())
        assertNull(store.forOrigin("http://example.com").firstOrNull())
        assertFalse(store.backupTaken)
    }
}

class LoginOriginTests {
    @Test fun typedWebsitesBecomeOrigins() {
        assertEquals("https://example.com", sleepy.haven.browser.ui.sheets.originOf("example.com"))
        assertEquals("https://example.com", sleepy.haven.browser.ui.sheets.originOf(" https://Example.com/login?x=1 "))
        assertEquals("http://example.com:8080", sleepy.haven.browser.ui.sheets.originOf("http://example.com:8080/a"))
    }

    @Test fun unusableWebsitesAreRejected() {
        assertNull(sleepy.haven.browser.ui.sheets.originOf(""))
        assertNull(sleepy.haven.browser.ui.sheets.originOf("ftp://example.com"))
        assertNull(sleepy.haven.browser.ui.sheets.originOf("not a url"))
    }
}

class LoginDomainTests {
    private val store = LoginStore(object : LoginPersistence {
        var text: String? = null
        override fun read() = text
        override fun write(value: String): Boolean { text = value; return true }
    })

    @Test fun domainLookupCoversSubdomainsAndIgnoresLookalikes() {
        store.save(LoginInput("https://example.com", "https://example.com", null, "a", "1"))
        store.save(LoginInput("https://accounts.example.com", "https://accounts.example.com", null, "b", "2"))
        store.save(LoginInput("https://notexample.com", "https://notexample.com", null, "c", "3"))
        assertEquals(setOf("a", "b"), store.forDomain("example.com").map { it.username }.toSet())
        assertEquals(setOf("a", "b"), store.forDomain("www.Example.com").map { it.username }.toSet())
        assertTrue(store.forDomain("").isEmpty())
    }
}
