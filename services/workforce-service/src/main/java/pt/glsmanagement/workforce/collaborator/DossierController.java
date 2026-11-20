package pt.glsmanagement.workforce.collaborator;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.io.IOException;

@RestController @RequestMapping("/api/collaborators/{collaboratorId}")
class DossierController {
    private final DossierService service;
    DossierController(DossierService service){this.service=service;}
    @GetMapping("/dossier") DossierData get(@PathVariable UUID collaboratorId){return service.get(collaboratorId);}
    @PutMapping("/dossier") DossierData save(@PathVariable UUID collaboratorId,@Valid @RequestBody DossierData data,@AuthenticationPrincipal Jwt jwt){return service.save(collaboratorId,data,actor(jwt));}
    @GetMapping("/documents") List<DossierService.Document> documents(@PathVariable UUID collaboratorId){return service.documents(collaboratorId);}
    @PostMapping(value="/documents",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseStatus(HttpStatus.CREATED)
    Map<String,UUID> upload(@PathVariable UUID collaboratorId,@RequestParam String title,@RequestParam String kind,@RequestParam MultipartFile file,@AuthenticationPrincipal Jwt jwt) throws IOException {return Map.of("id",service.upload(collaboratorId,title,kind,file.getBytes(),actor(jwt)));}
    @GetMapping("/documents/{id}") ResponseEntity<byte[]> download(@PathVariable UUID collaboratorId,@PathVariable UUID id){var doc=service.download(collaboratorId,id);String extension=doc.mediaType().equals("application/pdf")?"pdf":doc.mediaType().equals("image/png")?"png":"jpg";return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+id+"."+extension+"\"").contentType(MediaType.parseMediaType(doc.mediaType())).body(doc.content());}
    @DeleteMapping("/documents/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(@PathVariable UUID collaboratorId,@PathVariable UUID id){service.deleteDocument(collaboratorId,id);}
    private String actor(Jwt jwt){return Objects.requireNonNullElse(jwt.getClaimAsString("preferred_username"),jwt.getSubject());}
}
