package pt.glsmanagement.workforce.collaborator;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/** Operational reference only: never returns the personal collaborator dossier. */
@RestController
@RequestMapping({"/api/reference-data/drivers", "/api/workforce-service/reference-data/drivers"})
class DriverReferenceController {
    private final CollaboratorRepository repository;
    DriverReferenceController(CollaboratorRepository repository) { this.repository=repository; }
    record Driver(UUID id, String code, String name) {}
    @GetMapping List<Driver> list() {
        return repository.findAll().stream().filter(DriverReferenceController::eligible)
                .sorted(Comparator.comparing(c -> c.fullName, String.CASE_INSENSITIVE_ORDER))
                .map(c -> new Driver(c.id,c.code,c.fullName)).toList();
    }
    @GetMapping("/{id}") Driver get(@PathVariable UUID id) {
        var c=repository.findById(id).filter(DriverReferenceController::eligible)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        return new Driver(c.id,c.code,c.fullName);
    }
    private static boolean eligible(Collaborator c) {
        return c.active && ("DRIVER".equals(c.accountProfileId) || "2".equals(c.professionalCategoryId) || "3".equals(c.professionalCategoryId));
    }
}
