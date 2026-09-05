package com.betamuncher.app.donation

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ConsumeResponseListener
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.QueryProductDetailsResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PlayDonationManagerTest {
    private lateinit var client: BillingClient
    private lateinit var connectionListener: BillingClientStateListener
    private var ready = false
    private var purchases = emptyList<Purchase>()

    @Before
    fun setUp() {
        client = mockk()
        ready = false
        purchases = emptyList()
        every { client.isReady } answers { ready }
        every { client.startConnection(any()) } answers {
            connectionListener = firstArg()
            ready = true
            connectionListener.onBillingSetupFinished(result(BillingClient.BillingResponseCode.OK))
        }
        every { client.queryPurchasesAsync(any(), any()) } answers {
            secondArg<PurchasesResponseListener>().onQueryPurchasesResponse(
                result(BillingClient.BillingResponseCode.OK),
                purchases,
            )
        }
        every { client.queryProductDetailsAsync(any(), any()) } answers {
            secondArg<ProductDetailsResponseListener>().onProductDetailsResponse(
                result(BillingClient.BillingResponseCode.OK),
                QueryProductDetailsResult.create(emptyList(), emptyList()),
            )
        }
        every { client.consumeAsync(any(), any()) } answers {
            secondArg<ConsumeResponseListener>().onConsumeResponse(
                result(BillingClient.BillingResponseCode.OK),
                firstArg<ConsumeParams>().purchaseToken,
            )
        }
    }

    @Test
    fun `first connection restores a purchase whose callback was lost`() = runTest {
        purchases = listOf(purchase())
        val manager = manager()

        manager.tiers.first()
        advanceUntilIdle()

        verify(exactly = 1) { client.queryPurchasesAsync(any(), any()) }
        verify(exactly = 1) { client.consumeAsync(match { it.purchaseToken == "tip-token" }, any()) }
    }

    @Test
    fun `reconnection queries purchases completed while disconnected`() = runTest {
        val manager = manager()
        manager.tiers.first()
        purchases = listOf(purchase())
        ready = false

        connectionListener.onBillingServiceDisconnected()
        advanceUntilIdle()

        verify(exactly = 2) { client.queryPurchasesAsync(any(), any()) }
        verify(exactly = 1) { client.consumeAsync(any(), any()) }
    }

    @Test
    fun `already owned purchase response restores an unfinished tip`() = runTest {
        val manager = manager()
        manager.tiers.first()
        purchases = listOf(purchase())

        manager.onPurchasesUpdated(result(BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED), null)
        advanceUntilIdle()

        verify(exactly = 2) { client.queryPurchasesAsync(any(), any()) }
        verify(exactly = 1) { client.consumeAsync(any(), any()) }
    }

    @Test
    fun `transient consumption failure is retried before thanking the user`() = runTest {
        purchases = listOf(purchase())
        var attempts = 0
        every { client.consumeAsync(any(), any()) } answers {
            attempts++
            secondArg<ConsumeResponseListener>().onConsumeResponse(
                result(
                    if (attempts == 1) {
                        BillingClient.BillingResponseCode.NETWORK_ERROR
                    } else {
                        BillingClient.BillingResponseCode.OK
                    },
                ),
                "tip-token",
            )
        }
        val manager = manager()
        val messages = collectMessages(manager)

        manager.tiers.first()
        runCurrent()
        assertTrue(messages.isEmpty())
        advanceUntilIdle()

        assertEquals(2, attempts)
        assertEquals(listOf("Thank you for supporting BetaMuncher"), messages)
    }

    @Test
    fun `exhausted consumption retries report failure and a later visit retries the purchase`() = runTest {
        purchases = listOf(purchase())
        var consumeCode = BillingClient.BillingResponseCode.NETWORK_ERROR
        every { client.consumeAsync(any(), any()) } answers {
            secondArg<ConsumeResponseListener>().onConsumeResponse(result(consumeCode), "tip-token")
        }
        val manager = manager()
        val messages = collectMessages(manager)

        manager.tiers.first()
        advanceUntilIdle()

        verify(exactly = 3) { client.consumeAsync(any(), any()) }
        assertEquals(listOf("Your tip could not be finalized. Reopen Settings to retry."), messages)
        consumeCode = BillingClient.BillingResponseCode.OK

        manager.tiers.first()
        advanceUntilIdle()

        verify(exactly = 4) { client.consumeAsync(any(), any()) }
        assertEquals("Thank you for supporting BetaMuncher", messages.last())
    }

    @Test
    fun `pending purchases are not consumed or thanked`() = runTest {
        purchases = listOf(purchase(state = Purchase.PurchaseState.PENDING))
        val manager = manager()
        val messages = collectMessages(manager)

        manager.tiers.first()
        advanceUntilIdle()

        verify(exactly = 0) { client.consumeAsync(any(), any()) }
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `duplicate query and update callbacks consume and thank only once`() = runTest {
        val purchase = purchase()
        purchases = listOf(purchase)
        lateinit var consumeListener: ConsumeResponseListener
        every { client.consumeAsync(any(), any()) } answers {
            consumeListener = secondArg()
        }
        val manager = manager()
        val messages = collectMessages(manager)
        manager.tiers.first()
        runCurrent()

        manager.onPurchasesUpdated(result(BillingClient.BillingResponseCode.OK), mutableListOf(purchase))
        runCurrent()
        verify(exactly = 1) { client.consumeAsync(any(), any()) }
        consumeListener.onConsumeResponse(result(BillingClient.BillingResponseCode.OK), "tip-token")
        runCurrent()
        manager.onPurchasesUpdated(result(BillingClient.BillingResponseCode.OK), mutableListOf(purchase))
        advanceUntilIdle()

        verify(exactly = 1) { client.consumeAsync(any(), any()) }
        assertEquals(listOf("Thank you for supporting BetaMuncher"), messages)
    }

    @Test
    fun `failed setup does not query or consume and reports exhausted recovery`() = runTest {
        every { client.startConnection(any()) } answers {
            firstArg<BillingClientStateListener>().onBillingSetupFinished(
                result(BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE),
            )
        }
        val manager = manager()
        val messages = collectMessages(manager)

        assertTrue(manager.tiers.first().isEmpty())
        advanceUntilIdle()

        verify(exactly = 0) { client.queryPurchasesAsync(any(), any()) }
        verify(exactly = 0) { client.queryProductDetailsAsync(any(), any()) }
        assertEquals(listOf("Could not restore Play purchases. Reopen Settings to retry."), messages)
    }

    @Test
    fun `failed purchase query retries even when the connection remains ready`() = runTest {
        var attempts = 0
        every { client.queryPurchasesAsync(any(), any()) } answers {
            attempts++
            secondArg<PurchasesResponseListener>().onQueryPurchasesResponse(
                result(
                    if (attempts == 1) {
                        BillingClient.BillingResponseCode.NETWORK_ERROR
                    } else {
                        BillingClient.BillingResponseCode.OK
                    },
                ),
                listOf(purchase()),
            )
        }
        val manager = manager()

        manager.tiers.first()
        runCurrent()
        verify(exactly = 0) { client.consumeAsync(any(), any()) }
        advanceUntilIdle()

        assertEquals(2, attempts)
        verify(exactly = 1) { client.consumeAsync(any(), any()) }
    }

    @Test
    fun `non-retryable consumption failure is not mistaken for success`() = runTest {
        purchases = listOf(purchase())
        every { client.consumeAsync(any(), any()) } answers {
            secondArg<ConsumeResponseListener>().onConsumeResponse(
                result(BillingClient.BillingResponseCode.DEVELOPER_ERROR),
                "tip-token",
            )
        }
        val manager = manager()
        val messages = collectMessages(manager)

        manager.tiers.first()
        advanceUntilIdle()

        verify(exactly = 1) { client.consumeAsync(any(), any()) }
        assertFalse(messages.any { it.startsWith("Thank you") })
        assertEquals(1, messages.size)
    }

    private fun TestScope.manager() = PlayDonationManager(
        createBillingClient = { client },
        productIds = listOf("donate_small"),
        scope = this,
    )

    private fun TestScope.collectMessages(manager: PlayDonationManager): MutableList<String> {
        val messages = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { manager.messages.toList(messages) }
        return messages
    }

    private fun purchase(state: Int = Purchase.PurchaseState.PURCHASED): Purchase = mockk {
        every { purchaseToken } returns "tip-token"
        every { purchaseState } returns state
        every { products } returns listOf("donate_small")
    }

    private fun result(code: Int) = BillingResult.newBuilder().setResponseCode(code).build()
}
