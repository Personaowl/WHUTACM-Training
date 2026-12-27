package com.whut.training.service;

import com.whut.training.domain.dto.TrainingExportRequest;
import com.whut.training.domain.dto.WeeklyTrainingReport;
import com.whut.training.service.exporting.TrainingExportDataLoader;
import com.whut.training.service.exporting.TrainingWorkbookWriter;
import org.springframework.stereotype.Service;

/** Coordinates export data preparation and workbook rendering, keeping the HTTP result contract. */
@Service
public class TrainingExcelExportService {
    private final TrainingExportDataLoader dataLoader;
    private final TrainingWorkbookWriter workbookWriter;

    public TrainingExcelExportService(TrainingExportDataLoader dataLoader, TrainingWorkbookWriter workbookWriter) {
        this.dataLoader = dataLoader;
        this.workbookWriter = workbookWriter;
    }

    public ExportResult export(TrainingExportRequest request) {
        var data = dataLoader.load(request);
        return new ExportResult(data.filename(), workbookWriter.write(data));
    }

    public ExportResult exportWeek(WeeklyTrainingReport report, boolean activeOnly, boolean hideRealNames) {
        String scope = (activeOnly ? "_仅现役" : "") + (hideRealNames ? "_隐藏姓名" : "");
        return new ExportResult("WHUT-ACM_周训练_" + report.weekStart() + scope + ".xlsx",
                workbookWriter.writeWeek(report, activeOnly, hideRealNames));
    }

    public record ExportResult(String filename, byte[] content) { }
}
