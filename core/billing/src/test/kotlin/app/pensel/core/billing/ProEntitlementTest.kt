package app.pensel.core.billing

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProEntitlementTest {
    @Test fun aPurchaseUnlocks() {
        assertThat(ProEntitlement.owned(previous = false, boughtNow = true, definite = false)).isTrue()
    }

    @Test fun anUpdateWithoutThePurchaseKeepsTheLastAnswer() {
        assertThat(ProEntitlement.owned(previous = true, boughtNow = false, definite = false)).isTrue()
        assertThat(ProEntitlement.owned(previous = false, boughtNow = false, definite = false)).isFalse()
    }

    @Test fun onlyAFullQueryLocksAgain() {
        // A refund: Play's list of owned products no longer has Pro.
        assertThat(ProEntitlement.owned(previous = true, boughtNow = false, definite = true)).isFalse()
    }
}
