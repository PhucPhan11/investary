package com.investary.vault.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

import com.investary.vault.application.VaultViews.SyncResult;
import com.investary.vault.persistence.VaultNoteStore;
import com.investary.vault.storage.VaultFiles;
import com.investary.vault.storage.VaultProperties;

class VaultSyncServiceTest {

    @TempDir
    Path temp;

    @Test
    void missingNotesFolderRemovesNothing() {
        VaultNoteStore store = mock(VaultNoteStore.class);
        TransactionTemplate transactions = mock(TransactionTemplate.class);
        VaultFiles files = new VaultFiles(new VaultProperties(temp.resolve("does-not-exist"), DataSize.ofMegabytes(2), 100));
        VaultSyncService sync = new VaultSyncService(files, store, mock(ApplicationEventPublisher.class), transactions);

        SyncResult result = sync.sync();

        assertThat(result.rootFound()).isFalse();
        assertThat(result.removed()).isZero();
        verifyNoInteractions(store, transactions);
    }
}
