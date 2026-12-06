package com.devguard.integrity.source;

import com.devguard.integrity.source.DataSourceDtos.CreatePostgresRequest;
import com.devguard.integrity.source.DataSourceDtos.DataSourceView;
import com.devguard.integrity.source.DataSourceDtos.PreviewView;
import com.devguard.integrity.source.DataSourceDtos.TestResultView;
import com.devguard.integrity.source.DataSourceDtos.UpdateDataSourceRequest;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 *   GET    .../data-sources                 lista (sem segredos)
 *   POST   .../data-sources                 nova fonte PostgreSQL (JSON)
 *   POST   .../data-sources/csv             nova fonte CSV (multipart: name, environmentId, file)
 *   GET    .../data-sources/{id}            detalhe
 *   PATCH  .../data-sources/{id}            altera (inclusive troca de senha)
 *   DELETE .../data-sources/{id}            remove
 *   POST   .../data-sources/{id}/test       testa a conexão
 *   GET    .../data-sources/{id}/preview    primeiras linhas (CSV)
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/data-sources")
public class DataSourceController {

    private final DataSourceService service;

    public DataSourceController(DataSourceService service) {
        this.service = service;
    }

    @GetMapping
    public List<DataSourceView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                     @PathVariable UUID projectId) {
        return service.list(organizationId, CurrentUser.id(jwt), projectId);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DataSourceView createPostgres(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                         @PathVariable UUID projectId,
                                         @Valid @RequestBody CreatePostgresRequest request, HttpServletRequest http) {
        return service.createPostgres(organizationId, CurrentUser.id(jwt), projectId, request, http.getRemoteAddr());
    }

    @PostMapping(path = "/csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DataSourceView uploadCsv(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                    @PathVariable UUID projectId, @RequestParam String name,
                                    @RequestParam UUID environmentId, @RequestParam("file") MultipartFile file,
                                    HttpServletRequest http) {
        return service.uploadCsv(organizationId, CurrentUser.id(jwt), projectId, name, environmentId, file,
                http.getRemoteAddr());
    }

    @GetMapping("/{sourceId}")
    public DataSourceView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                              @PathVariable UUID projectId, @PathVariable UUID sourceId) {
        return service.get(organizationId, CurrentUser.id(jwt), projectId, sourceId);
    }

    @PatchMapping("/{sourceId}")
    public DataSourceView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                 @PathVariable UUID projectId, @PathVariable UUID sourceId,
                                 @Valid @RequestBody UpdateDataSourceRequest request, HttpServletRequest http) {
        return service.update(organizationId, CurrentUser.id(jwt), projectId, sourceId, request, http.getRemoteAddr());
    }

    @DeleteMapping("/{sourceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, @PathVariable UUID sourceId, HttpServletRequest http) {
        service.delete(organizationId, CurrentUser.id(jwt), projectId, sourceId, http.getRemoteAddr());
    }

    @PostMapping("/{sourceId}/test")
    public TestResultView test(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                               @PathVariable UUID projectId, @PathVariable UUID sourceId, HttpServletRequest http) {
        return service.test(organizationId, CurrentUser.id(jwt), projectId, sourceId, http.getRemoteAddr());
    }

    @GetMapping("/{sourceId}/preview")
    public PreviewView preview(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                               @PathVariable UUID projectId, @PathVariable UUID sourceId) {
        return service.preview(organizationId, CurrentUser.id(jwt), projectId, sourceId);
    }
}
