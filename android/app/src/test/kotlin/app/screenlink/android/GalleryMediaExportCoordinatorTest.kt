package app.screenlink.android

import app.screenlink.android.viewmodel.GalleryExportItemOutcome
import app.screenlink.android.viewmodel.GalleryMediaExportCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class GalleryMediaExportCoordinatorTest {

    private class FakeGalleryDestination(
        private val existingNames: MutableSet<String> = mutableSetOf(),
        private val failingNames: Set<String> = emptySet(),
        private val throwingNames: Set<String> = emptySet()
    ) {
        val writtenNames = mutableListOf<String>()

        fun export(name: String): GalleryExportItemOutcome {
            if (name in throwingNames) throw IOException("Simulated MediaStore error for $name")
            if (name in existingNames) return GalleryExportItemOutcome.ALREADY_EXISTS
            if (name in failingNames) return GalleryExportItemOutcome.FAILED
            existingNames.add(name)
            writtenNames.add(name)
            return GalleryExportItemOutcome.EXPORTED
        }
    }

    @Test
    fun fullSuccessExportsAllItemsAndFormatsSuccessMessage() {
        val dest = FakeGalleryDestination()
        val report = GalleryMediaExportCoordinator.runExport(
            items = listOf("foto1.jpg", "video1.mp4"),
            apiSupported = true,
            exportItem = dest::export
        )

        assertEquals(2, report.total)
        assertEquals(2, report.exported)
        assertEquals(0, report.alreadyExists)
        assertEquals(0, report.failed)
        assertEquals(listOf("foto1.jpg", "video1.mp4"), dest.writtenNames)
        assertEquals(
            "2 arquivos salvos em Pictures/Movies/Music › ScreenLink",
            GalleryMediaExportCoordinator.formatNotice(report)
        )
    }

    @Test
    fun allAlreadyExistingWithoutFailuresReportsAllSaved() {
        val dest = FakeGalleryDestination(existingNames = mutableSetOf("foto1.jpg", "foto2.jpg"))
        val report = GalleryMediaExportCoordinator.runExport(
            items = listOf("foto1.jpg", "foto2.jpg"),
            apiSupported = true,
            exportItem = dest::export
        )

        assertEquals(0, report.exported)
        assertEquals(2, report.alreadyExists)
        assertEquals(0, report.failed)
        assertEquals(
            "Todas as mídias já estão salvas na galeria.",
            GalleryMediaExportCoordinator.formatNotice(report)
        )
    }

    @Test
    fun partialExportWithExistingAndFailuresNeverClaimsAllSaved() {
        val dest = FakeGalleryDestination(
            existingNames = mutableSetOf("foto1.jpg"),
            failingNames = setOf("video2.mp4"),
            throwingNames = setOf("audio3.m4a")
        )
        val report = GalleryMediaExportCoordinator.runExport(
            items = listOf("foto1.jpg", "video2.mp4", "audio3.m4a"),
            apiSupported = true,
            exportItem = dest::export
        )

        assertEquals(3, report.total)
        assertEquals(0, report.exported)
        assertEquals(1, report.alreadyExists)
        assertEquals(2, report.failed)

        val notice = GalleryMediaExportCoordinator.formatNotice(report)
        assertFalse(notice.contains("Todas as mídias já estão salvas"))
        assertEquals("Exportação parcial: 1 já existente, 2 falhas.", notice)
    }

    @Test
    fun partialExportDifferentiatesExportedAlreadyExistingAndFailedTogether() {
        val dest = FakeGalleryDestination(
            existingNames = mutableSetOf("foto1.jpg"),
            failingNames = setOf("video3.mp4")
        )
        val report = GalleryMediaExportCoordinator.runExport(
            items = listOf("foto1.jpg", "foto2.jpg", "video3.mp4", "foto4.jpg"),
            apiSupported = true,
            exportItem = dest::export
        )

        assertEquals(4, report.total)
        assertEquals(2, report.exported)
        assertEquals(1, report.alreadyExists)
        assertEquals(1, report.failed)
        assertEquals(
            "Exportação parcial: 2 exportadas, 1 já existente, 1 falha.",
            GalleryMediaExportCoordinator.formatNotice(report)
        )
    }

    @Test
    fun exportedPlusAlreadyExistingWithZeroFailuresSeparatesBothCounts() {
        val dest = FakeGalleryDestination(existingNames = mutableSetOf("foto1.jpg"))
        val report = GalleryMediaExportCoordinator.runExport(
            items = listOf("foto1.jpg", "foto2.jpg"),
            apiSupported = true,
            exportItem = dest::export
        )

        assertEquals(1, report.exported)
        assertEquals(1, report.alreadyExists)
        assertEquals(0, report.failed)
        assertEquals(
            "1 exportada · 1 já existente na galeria.",
            GalleryMediaExportCoordinator.formatNotice(report)
        )
    }

    @Test
    fun totalErrorEmptyListAndUnsupportedApiReportExplicitMessages() {
        val dest = FakeGalleryDestination(
            failingNames = setOf("a.jpg"),
            throwingNames = setOf("b.mp4")
        )
        val errReport = GalleryMediaExportCoordinator.runExport(
            items = listOf("a.jpg", "b.mp4"),
            apiSupported = true,
            exportItem = dest::export
        )
        assertEquals(0, errReport.exported)
        assertEquals(0, errReport.alreadyExists)
        assertEquals(2, errReport.failed)
        assertEquals(
            "Não foi possível salvar 2 arquivos na galeria.",
            GalleryMediaExportCoordinator.formatNotice(errReport)
        )

        val emptyReport = GalleryMediaExportCoordinator.runExport(
            items = emptyList<String>(),
            apiSupported = true,
            exportItem = dest::export
        )
        assertEquals(
            "Nenhuma mídia local para salvar na galeria.",
            GalleryMediaExportCoordinator.formatNotice(emptyReport)
        )

        val oldApiReport = GalleryMediaExportCoordinator.runExport(
            items = listOf("a.jpg"),
            apiSupported = false,
            exportItem = dest::export
        )
        assertTrue(oldApiReport.unsupportedApi)
        assertEquals(
            "Exportação automática requer Android 10 ou superior.",
            GalleryMediaExportCoordinator.formatNotice(oldApiReport)
        )
    }
}
