package inventory.controller;

import inventory.dto.ImportResult;
import inventory.exception.InvalidFileException;
import inventory.service.ImportService;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
class ImportController {

    private final ImportService importService;

    ImportController(ImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/api/imports")
    ImportResult importWorkbook(@RequestParam MultipartFile file) {
        if (file.isEmpty()) {
            throw new InvalidFileException("The file is empty");
        }
        return importService.importWorkbook(file);
    }
}
