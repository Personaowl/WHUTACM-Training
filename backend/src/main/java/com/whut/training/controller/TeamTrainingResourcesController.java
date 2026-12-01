package com.whut.training.controller;

import com.whut.training.common.ApiResponse;
import com.whut.training.context.UserContext;
import com.whut.training.domain.dto.TeamTrainingAttendance;
import com.whut.training.domain.dto.TeamTrainingResources;
import com.whut.training.service.TeamTrainingResourcesService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/team-training-contests/{id}")
public class TeamTrainingResourcesController {
    private final TeamTrainingResourcesService service;

    public TeamTrainingResourcesController(TeamTrainingResourcesService service) {
        this.service = service;
    }

    @GetMapping("/resources")
    public ApiResponse<TeamTrainingResources> resources(@PathVariable long id) {
        return ApiResponse.ok(service.read(UserContext.getCurrentUser(), id));
    }

    @PostMapping("/standings/sync")
    public ApiResponse<Void> sync(@PathVariable long id) {
        service.sync(UserContext.getCurrentUser(), id);
        return ApiResponse.ok();
    }

    @GetMapping("/attendance")
    public ApiResponse<TeamTrainingAttendance> attendance(@PathVariable long id) {
        return ApiResponse.ok(service.attendance(UserContext.getCurrentUser(), id));
    }

    @PostMapping(value = "/standings/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Void> importStandings(@PathVariable long id, @RequestPart("file") MultipartFile file) {
        service.importStandings(UserContext.getCurrentUser(), id, file);
        return ApiResponse.ok();
    }

    @PostMapping(value = "/editorials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Void> upload(@PathVariable long id, @RequestPart("file") MultipartFile file) {
        service.upload(UserContext.getCurrentUser(), id, file);
        return ApiResponse.ok();
    }

    @GetMapping("/editorials/{fileId}/download")
    public ResponseEntity<byte[]> download(@PathVariable long id, @PathVariable long fileId) {
        var file = service.download(UserContext.getCurrentUser(), id, fileId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .body(file.bytes());
    }

    @DeleteMapping("/editorials/{fileId}")
    public ApiResponse<Void> remove(@PathVariable long id, @PathVariable long fileId) {
        service.remove(UserContext.getCurrentUser(), id, fileId);
        return ApiResponse.ok();
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> missingFile() {
        return ResponseEntity.badRequest().body(ApiResponse.fail(400, "请选择上传文件"));
    }
}
