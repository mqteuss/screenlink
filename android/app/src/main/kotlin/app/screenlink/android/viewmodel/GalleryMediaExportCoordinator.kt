package app.screenlink.android.viewmodel

enum class GalleryExportItemOutcome {
    EXPORTED,
    ALREADY_EXISTS,
    FAILED
}

data class GalleryExportReport(
    val total: Int,
    val exported: Int,
    val alreadyExists: Int,
    val failed: Int,
    val unsupportedApi: Boolean = false
)

/**
 * Coordinates batch media export to the public gallery and produces accurate
 * user-facing summaries differentiating newly exported files, files already
 * present in the destination, and failed writes.
 */
object GalleryMediaExportCoordinator {

    fun <T> runExport(
        items: List<T>,
        apiSupported: Boolean,
        exportItem: (T) -> GalleryExportItemOutcome
    ): GalleryExportReport {
        if (items.isEmpty()) {
            return GalleryExportReport(total = 0, exported = 0, alreadyExists = 0, failed = 0)
        }
        if (!apiSupported) {
            return GalleryExportReport(
                total = items.size,
                exported = 0,
                alreadyExists = 0,
                failed = 0,
                unsupportedApi = true
            )
        }

        var exported = 0
        var alreadyExists = 0
        var failed = 0

        for (item in items) {
            val outcome = runCatching { exportItem(item) }
                .getOrDefault(GalleryExportItemOutcome.FAILED)
            when (outcome) {
                GalleryExportItemOutcome.EXPORTED -> exported += 1
                GalleryExportItemOutcome.ALREADY_EXISTS -> alreadyExists += 1
                GalleryExportItemOutcome.FAILED -> failed += 1
            }
        }

        return GalleryExportReport(
            total = items.size,
            exported = exported,
            alreadyExists = alreadyExists,
            failed = failed
        )
    }

    fun formatNotice(report: GalleryExportReport): String = when {
        report.unsupportedApi -> "Exportação automática requer Android 10 ou superior."
        report.total == 0 -> "Nenhuma mídia local para salvar na galeria."
        report.failed > 0 && report.exported == 0 && report.alreadyExists == 0 -> {
            val noun = if (report.failed == 1) "1 arquivo" else "${report.failed} arquivos"
            "Não foi possível salvar $noun na galeria."
        }
        report.failed > 0 -> {
            val parts = buildList {
                if (report.exported > 0) {
                    add(if (report.exported == 1) "1 exportada" else "${report.exported} exportadas")
                }
                if (report.alreadyExists > 0) {
                    add(if (report.alreadyExists == 1) "1 já existente" else "${report.alreadyExists} já existentes")
                }
                add(if (report.failed == 1) "1 falha" else "${report.failed} falhas")
            }
            "Exportação parcial: ${parts.joinToString(", ")}."
        }
        report.exported > 0 && report.alreadyExists == 0 -> {
            val noun = if (report.exported == 1) "arquivo salvo" else "arquivos salvos"
            "${report.exported} $noun em Pictures/Movies/Music › ScreenLink"
        }
        report.exported > 0 && report.alreadyExists > 0 -> {
            val expLabel = if (report.exported == 1) "1 exportada" else "${report.exported} exportadas"
            val skipLabel = if (report.alreadyExists == 1) "1 já existente" else "${report.alreadyExists} já existentes"
            "$expLabel · $skipLabel na galeria."
        }
        else -> "Todas as mídias já estão salvas na galeria."
    }
}
