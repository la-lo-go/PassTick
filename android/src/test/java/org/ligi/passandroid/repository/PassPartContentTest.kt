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
        return partContent(source, PartPlan(listOf(own), null), null, emptyList()).pass
    }

    private fun image(content: Int) = byteArrayOf(content.toByte())

    private fun keptArtwork(isAppMade: Boolean, stored: Map<PassArtworkKind, Int>, issuer: List<Int>): List<PassArtworkKind> {
        val artwork = stored.map { (kind, content) -> PassArtworkSnapshot(kind, image(content)) }
        val source = part().copy(barcodes = listOf(own), artwork = artwork, isAppMade = isAppMade)
        return partContent(source, PartPlan(listOf(own), null), null, issuer.map(::image)).pass.artwork.map { it.kind }
    }

    private val stored = mapOf(PassArtworkKind.ICON to 1, PassArtworkKind.LOGO to 2, PassArtworkKind.FOOTER to 3)

    @Test
    fun aPassMadeInTheAppKeepsNoStoredImage() {
        assertThat(keptArtwork(isAppMade = true, stored, issuer = listOf(1, 2, 3))).isEmpty()
    }

    @Test
    fun aReplacedImageOfAnIssuerPassIsLeftOut() {
        val replaced = stored + (PassArtworkKind.STRIP to 9)

        assertThat(keptArtwork(isAppMade = false, replaced, issuer = listOf(1, 3, 4)))
            .containsExactly(PassArtworkKind.ICON, PassArtworkKind.FOOTER)
        assertThat(keptArtwork(isAppMade = false, replaced, issuer = emptyList())).isEmpty()
    }

    @Test
    fun anUnchangedIssuerPassKeepsItsImages() {
        assertThat(keptArtwork(isAppMade = false, stored, issuer = listOf(3, 2, 1))).containsExactlyElementsOf(stored.keys)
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
    fun aFieldWithAKeyOfAnotherCodeGoesAway() {
        val kept = field("Seat", "12").copy(key = "seat")

        val part = part(fields = listOf(kept, field("Seat", "13").copy(key = "seat-ticket-two")))

        assertThat(part.fields).containsExactly(kept)
    }

    @Test
    fun aFieldWithAHintOfAnotherCodeGoesAway() {
        val kept = field("Seat", "12").copy(hint = "backFields")

        val part = part(fields = listOf(kept, field("Seat", "13").copy(hint = "ticket-two")))

        assertThat(part.fields).containsExactly(kept)
    }

    @Test
    fun theCreatorAndThePlaceNamesFollowTheSameRule() {
        val source = part().copy(
            barcodes = listOf(own, other),
            creator = "Seller ticket-two",
            locations = listOf(PassLocationSnapshot("Gate A-2", 1.0, 2.0), PassLocationSnapshot("Arena", 3.0, 4.0)),
        )

        val part = partContent(source, PartPlan(listOf(own), null), null, emptyList()).pass

        assertThat(part.creator).isNull()
        assertThat(part.locations)
            .containsExactly(PassLocationSnapshot(null, 1.0, 2.0), PassLocationSnapshot("Arena", 3.0, 4.0))
    }

    @Test
    fun aDescriptionWithATextOfAnotherCodeGoesAway() {
        assertThat(part("Concert").description).isEqualTo("Concert")
        assertThat(part("Concert A-2").description).isEmpty()
    }
}
