package com.opendatajungle.knowledge.api.client.controller;

import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.service.FolderUseCase;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import com.opendatajungle.knowledge.api.client.dto.FolderResponse;
import com.opendatajungle.knowledge.api.infra.conf.security.SecurityExpressions;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/folders")
public class FolderController {
    private final FolderUseCase folderUseCase;

    public FolderController(FolderUseCase folderUseCase) {
        this.folderUseCase = folderUseCase;
    }

    @PostMapping
    @PreAuthorize(SecurityExpressions.FOLDERS_WRITE)
    @ResponseStatus(HttpStatus.CREATED)
    public FolderResponse create(@Valid @RequestBody FolderRequest request) {
        Folder folder = new Folder(request.name(), request.path(), request.groupIds(), null);
        Folder created = folderUseCase.create(folder);
        return FolderResponse.toResponse(created);
    }

    @GetMapping
    @PreAuthorize(SecurityExpressions.FOLDERS_READ)
    public List<FolderResponse> listAll() {
        List<Folder> folders = folderUseCase.listAll();
        return folders.stream()
                .map(FolderResponse::toResponse)
                .toList();
    }

    /**
     * Returns the roots of the forest the caller can read: the readable folders with no readable ancestor under
     * {@code under}, which is itself excluded.
     * <p>
     * {@code under} is a filter, not a resource: the caller needs no read access on it, which is what lets them
     * reach a readable folder buried under parents hidden from them.
     */
    @GetMapping("/roots")
    @PreAuthorize(SecurityExpressions.FOLDERS_READ)
    public List<FolderResponse> listRoots(@RequestParam(defaultValue = Folder.ROOT_PATH) String under) {
        return folderUseCase.listRoots(under).stream()
                .map(FolderResponse::toResponse)
                .toList();
    }

    /**
     * Returns the caller's own personal folder, creating it on the first call.
     * <p>
     * The read scope is deliberate, even though this endpoint can write: the only write it performs is the lazy
     * creation of the caller's own, empty personal folder, which no other user can reach.
     */
    @PostMapping("/me")
    @PreAuthorize(SecurityExpressions.FOLDERS_READ)
    public FolderResponse getMyDefaultFolder() {
        Folder folder = folderUseCase.getOrCreateDefaultFolder();
        return FolderResponse.toResponse(folder);
    }

    @GetMapping("/{id}")
    @PreAuthorize(SecurityExpressions.FOLDERS_READ)
    public FolderResponse getById(@PathVariable UUID id) {
        return FolderResponse.toResponse(folderUseCase.getById(id));
    }

    @GetMapping("/{id}/children")
    @PreAuthorize(SecurityExpressions.FOLDERS_READ)
    public List<FolderResponse> findAllChildren(@PathVariable UUID id) {
        return folderUseCase.findAllChildren(id).stream()
                .map(FolderResponse::toResponse)
                .toList();
    }

    @PutMapping("/{id}")
    @PreAuthorize(SecurityExpressions.FOLDERS_WRITE)
    public FolderResponse update(@PathVariable UUID id, @Valid @RequestBody FolderRequest request) {
        Folder folder = new Folder(id, request.name(), request.path(), request.groupIds(), null);
        Folder updated = folderUseCase.update(folder);
        return FolderResponse.toResponse(updated);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(SecurityExpressions.FOLDERS_DELETE)
    public void delete(@PathVariable UUID id) {
        folderUseCase.delete(id);
    }
}
