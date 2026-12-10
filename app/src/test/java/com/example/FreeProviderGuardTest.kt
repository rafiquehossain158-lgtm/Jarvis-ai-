package com.example

import com.example.imageedit.EditProvider
import com.example.imageedit.FreeProviderGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FREE-ONLY policy tests: paid models must always be blocked, only the
 * verified free Cloudflare model is allowed, and NO Pollinations model is
 * treated as zero-cost (none could be verified).
 */
class FreeProviderGuardTest {

    @Test
    fun cloudflareFreeModelAllowed() {
        assertTrue(
            FreeProviderGuard.isModelAllowed(
                EditProvider.CLOUDFLARE,
                "@cf/black-forest-labs/flux-1-kontext-dev"
            )
        )
    }

    @Test
    fun paidFamiliesBlockedEverywhere() {
        val paid = listOf(
            "gpt-image-1", "gpt-image-1.5", "dall-e-3", "dall-e-2",
            "gemini-2.5-flash-image", "gemini-3.1-flash-image", "imagen-4.0",
            "nano-banana-pro", "@cf/black-forest-labs/flux-1-kontext-pro",
            "flux-kontext-max", "seedream-4"
        )
        EditProvider.entries.forEach { provider ->
            paid.forEach { model ->
                assertFalse("$provider must block $model", FreeProviderGuard.isModelAllowed(provider, model))
                assertTrue("$model must be detected as paid family", FreeProviderGuard.isPaidFamilyModel(model))
            }
        }
    }

    @Test
    fun pollinationsHasNoVerifiedZeroCostModels() {
        assertTrue(FreeProviderGuard.allowedModels(EditProvider.POLLINATIONS).isEmpty())
        assertFalse(FreeProviderGuard.isModelAllowed(EditProvider.POLLINATIONS, "kontext"))
        assertFalse(FreeProviderGuard.isModelAllowed(EditProvider.POLLINATIONS, "flux"))
        assertFalse(FreeProviderGuard.isModelAllowed(EditProvider.POLLINATIONS, ""))
    }

    @Test
    fun onlyCloudflareHostAllowed() {
        assertTrue(FreeProviderGuard.isHostAllowed("https://api.cloudflare.com/client/v4/accounts/x/ai/run/y"))
        assertFalse(FreeProviderGuard.isHostAllowed("https://api.openai.com/v1/images/edits"))
        assertFalse(FreeProviderGuard.isHostAllowed("https://generativelanguage.googleapis.com/v1beta/models/x:generateContent"))
        assertFalse(FreeProviderGuard.isHostAllowed("https://gen.pollinations.ai/v1/images/edits"))
        assertFalse(FreeProviderGuard.isHostAllowed("not a url"))
    }

    @Test
    fun freeChainContainsNoPaidProvider() {
        assertEquals(
            listOf(EditProvider.CLOUDFLARE, EditProvider.POLLINATIONS),
            EditProvider.FREE_CHAIN
        )
        // Legacy stored ids resolve to the free chain head, never to a paid provider.
        assertEquals(EditProvider.CLOUDFLARE, EditProvider.fromId("openai"))
        assertEquals(EditProvider.CLOUDFLARE, EditProvider.fromId("gemini"))
        assertEquals(EditProvider.CLOUDFLARE, EditProvider.fromId(null))
    }

    @Test
    fun workersPaidSubscriptionDetected() {
        assertTrue(FreeProviderGuard.isPaidWorkersSubscription("WORKERS_PAID", 5.0, "Paid"))
        assertTrue(FreeProviderGuard.isPaidWorkersSubscription("WORKERS_PAID", 5.0, "Provisioned"))
        assertTrue(FreeProviderGuard.isPaidWorkersSubscription("workers_paid", 0.0, "Trial"))
        // Non-workers paid subs (e.g. storage) do not gate Workers AI billing…
        assertFalse(FreeProviderGuard.isPaidWorkersSubscription("STORAGE_PAID", 5.0, "Paid"))
        // …and cancelled/expired workers subs are not active billing risk.
        assertFalse(FreeProviderGuard.isPaidWorkersSubscription("WORKERS_PAID", 0.0, "Cancelled"))
        assertFalse(FreeProviderGuard.isPaidWorkersSubscription("WORKERS_PAID", 0.0, "Expired"))
        assertFalse(FreeProviderGuard.isPaidWorkersSubscription("", 0.0, ""))
    }

    @Test
    fun neuronBudgetCapsEditsWithinFreeAllocation() {
        assertEquals(10_000, FreeProviderGuard.FREE_DAILY_NEURON_BUDGET)
        assertTrue(FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT > 0)
        assertTrue(FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT <= FreeProviderGuard.FREE_DAILY_NEURON_BUDGET)
        // Effective daily edits under the neuron budget: at most 2 with the conservative estimate.
        val maxByNeurons = FreeProviderGuard.FREE_DAILY_NEURON_BUDGET / FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT
        assertEquals(2, maxByNeurons)
    }

    @Test
    fun blockedMessageMentionsNoChargeForPaid() {
        val msg = FreeProviderGuard.blockedMessage(EditProvider.CLOUDFLARE, "gpt-image-1")
        assertTrue(msg.contains("PAID_BLOCKED"))
        assertTrue(msg.contains("Nothing was charged"))
    }
}
