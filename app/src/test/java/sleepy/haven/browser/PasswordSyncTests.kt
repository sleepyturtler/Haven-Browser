package sleepy.haven.browser

import sleepy.haven.browser.sync.PasswordSyncService
import sleepy.haven.browser.sync.SyncedLogin
import sleepy.haven.browser.ui.browser.SyncedLoginAutofill
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasswordSyncTests {
    @Test
    fun decodesFirefoxPasswordRecordAndFallsBackToRecordId() {
        val decoded = PasswordSyncService.decodeRecord(
            "remote-id",
            JSONObject(
                """{"hostname":"https://example.com/login","username":"alice","password":"secret","usernameField":"email","passwordField":"pass"}""",
            ),
        )

        assertEquals(
            SyncedLogin(
                id = "remote-id",
                hostname = "https://example.com/login",
                formSubmitUrl = null,
                httpRealm = null,
                username = "alice",
                password = "secret",
                usernameField = "email",
                passwordField = "pass",
            ),
            decoded,
        )
    }

    @Test
    fun skipsInvalidAndPasswordlessRecords() {
        assertNull(PasswordSyncService.decodeRecord("id", JSONObject("""{"hostname":"http://example.com"}""")))
        assertNull(
            PasswordSyncService.decodeRecord(
                "id",
                JSONObject("""{"hostname":"https://example.com"}"""),
            ),
        )
    }

    @Test
    fun matchesOnlyTheSameHttpsOrigin() {
        val matching = login("https://EXAMPLE.com/login")
        val otherHost = login("https://accounts.example.com/")
        val insecure = login("http://example.com/")
        val otherPort = login("https://example.com:444/")

        assertEquals(
            listOf(matching),
            SyncedLoginAutofill.matchingForUrl(
                listOf(matching, otherHost, insecure, otherPort),
                "https://example.com/account?from=browser",
            ),
        )
        assertEquals(
            emptyList<SyncedLogin>(),
            SyncedLoginAutofill.matchingForUrl(listOf(matching), "http://example.com/account"),
        )
    }

    private fun login(hostname: String) = SyncedLogin(
        id = hostname,
        hostname = hostname,
        formSubmitUrl = null,
        httpRealm = null,
        username = "alice",
        password = "secret",
        usernameField = "",
        passwordField = "",
    )
}
