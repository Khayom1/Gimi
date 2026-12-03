package github.ponyhuang.gimi.core.apk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkSigningCompatibilityTest {

    @Test
    fun exactSingleSignerMatchIsCompatible() {
        val installed = snapshot(current = setOf("cert-a"))
        val candidate = snapshot(current = setOf("cert-a"))

        assertTrue(hasCompatibleSigningLineage(installed, candidate))
    }

    @Test
    fun forwardKeyRotationIsCompatibleWhenCandidateLineageContainsInstalledSigner() {
        val installed = snapshot(current = setOf("old-cert"))
        val candidate = snapshot(
            current = setOf("new-cert"),
            history = setOf("old-cert", "new-cert"),
        )

        assertTrue(hasCompatibleSigningLineage(installed, candidate))
    }

    @Test
    fun candidateSignedOnlyByAnOlderKeyCannotReplaceCurrentInstallation() {
        val installed = snapshot(
            current = setOf("new-cert"),
            history = setOf("old-cert", "new-cert"),
        )
        val candidate = snapshot(current = setOf("old-cert"))

        assertFalse(hasCompatibleSigningLineage(installed, candidate))
    }

    @Test
    fun unrelatedSingleSignerIsRejected() {
        assertFalse(
            hasCompatibleSigningLineage(
                snapshot(current = setOf("installed-cert")),
                snapshot(current = setOf("unrelated-cert")),
            ),
        )
    }

    @Test
    fun missingOrEmptySigningMetadataFailsClosed() {
        val valid = snapshot(current = setOf("cert-a"))

        assertFalse(hasCompatibleSigningLineage(null, valid))
        assertFalse(hasCompatibleSigningLineage(valid, null))
        assertFalse(hasCompatibleSigningLineage(snapshot(current = emptySet()), valid))
        assertFalse(hasCompatibleSigningLineage(valid, snapshot(current = emptySet())))
    }

    @Test
    fun multipleSignersMustMatchAsAnUnorderedSet() {
        val installed = snapshot(
            current = setOf("cert-a", "cert-b"),
            history = setOf("cert-a", "cert-b"),
            multiple = true,
        )
        val sameSigners = snapshot(
            current = setOf("cert-b", "cert-a"),
            history = setOf("cert-b", "cert-a"),
            multiple = true,
        )
        val extraSigner = snapshot(
            current = setOf("cert-a", "cert-b", "cert-c"),
            multiple = true,
        )

        assertTrue(hasCompatibleSigningLineage(installed, sameSigners))
        assertFalse(hasCompatibleSigningLineage(installed, extraSigner))
    }

    @Test
    fun singleAndMultipleSignerPackagesAreNotCompatible() {
        val single = snapshot(current = setOf("cert-a"))
        val multiple = snapshot(
            current = setOf("cert-a", "cert-b"),
            multiple = true,
        )

        assertFalse(hasCompatibleSigningLineage(single, multiple))
        assertFalse(hasCompatibleSigningLineage(multiple, single))
    }

    private fun snapshot(
        current: Set<String>,
        history: Set<String> = current,
        multiple: Boolean = false,
    ) = ApkSigningSnapshot(
        currentSigners = current,
        signingHistory = history,
        hasMultipleSigners = multiple,
    )
}
