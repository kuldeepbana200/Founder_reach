package com.proofr.founderreach.discovery;

import com.proofr.founderreach.api.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/discovery")
public class DiscoveryImportController {
    private static final Logger LOGGER = LoggerFactory.getLogger(DiscoveryImportController.class);
    private final DiscoveryImportService importService;

    public DiscoveryImportController(DiscoveryImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/import/csv")
    public DiscoverySearchTypes.ImportResponse importCsv(@RequestParam("file") MultipartFile file) {
        try {
            return importService.importCsv(file);
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("CSV import rejected", ex);
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CSV_IMPORT_INVALID",
                    "The CSV file could not be imported. Check its format and required fields.");
        }
    }
}
