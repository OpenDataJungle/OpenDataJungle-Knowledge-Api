package com.opendatajungle.knowledge.api.business.service.impl.folder;

import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.repository.FolderRepository;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import com.opendatajungle.knowledge.api.business.service.impl.FolderService;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
abstract class FolderServiceTestBase {
    static final UUID ALICE_ID = UUID.fromString("a11ce000-0000-0000-0000-000000000001");

    @Mock
    FolderRepository folderRepository;

    @Mock
    ReferenceDataUseCase referenceDataUseCase;

    @InjectMocks
    FolderService service;

    static Folder rootFolder() {
        return new Folder(UUID.randomUUID(), "", Folder.ROOT_PATH, null, List.of(), ALICE_ID, null, null);
    }

    // doReturn() rather than when(): strict stubs reject a second when() on the same method from outside the test class
    Folder givenWritableFolder(Folder folder) {
        doReturn(true).when(folderRepository).hasCurrentUserWriteAccess(folder.getId());
        doReturn(Optional.of(folder)).when(folderRepository).findById(folder.getId());
        return folder;
    }

    void givenWritableParent(String completePath) {
        UUID parentId = UUID.randomUUID();
        doReturn(Optional.of(parentId)).when(folderRepository).findFolderIdByCompletePath(completePath);
        doReturn(true).when(folderRepository).hasCurrentUserWriteAccess(parentId);
    }

    void givenIdentity(UUID userId) {
        lenient().when(referenceDataUseCase.getCurrentUserId()).thenReturn(userId);
    }
}
