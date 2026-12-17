package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.security.SecretVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name and firestore database id resources exist`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Mix Masti", context.getString(R.string.app_name))
        assertTrue(context.getString(R.string.firestore_database_id).isNotBlank())
    }

    @Test
    fun `secret vault masks api keys and redacts signatures from logs`() {
        val masked = SecretVault.maskKey("ABCD1234567890WXYZ")
        assertTrue(masked.startsWith("ABCD"))
        assertTrue(masked.endsWith("WXYZ"))
        assertTrue(!masked.contains("1234567890"))

        val redacted = SecretVault.redactSecrets("https://demo-api.binance.com/api/v3/order?symbol=BTCUSDT&signature=deadbeef123456")
        assertTrue(redacted.contains("signature=[REDACTED]"))
        assertTrue(!redacted.contains("deadbeef123456"))
    }

    @Test
    fun `secret vault isolates local storage per userId`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultA = SecretVault(context, "user_alpha_123")
        val vaultB = SecretVault(context, "user_beta_456")

        assertNotEquals(vaultA.prefsName, vaultB.prefsName)
        assertTrue(vaultA.prefsName.startsWith("mixmasti_encrypted_vault_"))
        assertTrue(vaultB.prefsName.startsWith("mixmasti_encrypted_vault_"))
    }
}
