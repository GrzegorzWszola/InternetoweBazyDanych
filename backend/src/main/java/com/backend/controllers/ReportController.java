package com.backend.controllers;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import com.backend.api.controllers.ReportsApi;
import com.backend.api.model.OverdueEntry;
import com.backend.services.ReportService;

import jakarta.validation.Valid;

@RestController
public class ReportController implements ReportsApi {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @Override
    public ResponseEntity<List<OverdueEntry>> getOverdueReport(@Valid LocalDate asOf) {
        return ResponseEntity.ok(reportService.getOverdueReport(asOf));
    }
}
