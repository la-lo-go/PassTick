package org.ligi.passandroid.repository

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.ligi.passandroid.export.PartPlan
import org.ligi.passandroid.model.pass.PassBarCodeFormat.QR_CODE
import org.ligi.passandroid.model.pass.PassType

/** The text of a part must not give away another ticket. */
class PassPartContentTest {
    private val own = PassBarcodeSnapshot(QR_CODE, "ticket-one", "A-1")
    private val other = PassBarcodeSnapshot(QR_CODE, "ticket-two", "A-2")

    private fun field(label: String, value: String, hidden: Boolean = false) =
        PassFieldSnapshot(null, label, value, hidden, null)

    private fun part(description: String = "Concert", fields: List<PassFieldSnapshot> = emptyList()): PassSnapshot {
        val source = PassSnapshot(
            "original", description, null, PassType.EVENT, 0, QR_CODE, own.message, own.alternativeText,
            fields, emptyList(), null,
            notes = "My friend has ticket-two",
            barcodes = listOf(own, other, PassBarcodeSnapshot(QR_CODE, "ticket-three", "")),
        )
        return partContent(source, PartPlan(listOf(own), null), null).pass
    }

    private fun artworkOfAPart(isAppMade: Boolean): List<PassArtworkKind> {
        val artwork = listOf(PassArtworkKind.ICON, PassArtworkKind.STRIP, PassArtworkKind.THUMBNAIL)
            .map { PassArtworkSnapshot(it, byteArrayOf(1)) }
        val source = part().copy(barcodes = listOf(own), artwork = artwork, isAppMade = isAppMade)
        return partContent(source, PartPlan(listOf(own), null), null).pass.artwork.map { it.kind }
    }

    @Test
    fun theTicketImagesOfAPassMadeInTheAppFollowThePhotoRule() {
        assertThat(artworkOfAPart(isAppMade = true)).containsExactly(PassArtworkKind.ICON)
        assertThat(artworkOfAPart(isAppMade = false))
            .containsExactly(PassArtworkKind.ICON, PassArtworkKind.STRIP, PassArtworkKind.THUMBNAIL)
    }

    @Test
    fun aPartHasNoNotes() {
        assertThat(part().notes).isEmpty()
    }

    @Test
    fun aFieldWithATextOfAnotherCodeGoesAway() {
        val kept = listOf(field("Seat", "12"), field("Code", "ticket-one A-1"))

        val part = part(
            fields = kept + listOf(
                field("Second", "ticket-two"),
                field("A-2", "friend"),
                field("Hidden", "id ticket-three", hidden = true),
            ),
        )

        assertThat(part.fields).isEqualTo(kept)
    }

    @Test
    fun aDescriptionWithATextOfAnotherCodeGoesAway() {
        assertThat(part("Concert").description).isEqualTo("Concert")
        assertThat(part("Concert A-2").description).isEmpty()
    }
}
