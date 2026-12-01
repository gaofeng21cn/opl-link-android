package cn.onepersonlab.opl.link

import android.security.NetworkSecurityPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalHostNetworkPolicyTest {
    @Test
    fun allowsCleartextOnlyForTheNumericStudioLoopback() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertTrue(policy.isCleartextTrafficPermitted("127.0.0.1"))
        for (host in listOf("localhost", "192.168.1.1", "link.medopl.com", "gateway.medopl.com")) {
            assertFalse(host, policy.isCleartextTrafficPermitted(host))
        }
    }
}
