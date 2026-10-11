package cn.campus.academic;

import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;

/** Local to this server. Advance after commit so in-flight old readers cannot repopulate a new generation. */
@Component
public class ReadModelVersion {
    private final AtomicLong version=new AtomicLong();
    public long current() { return version.get(); }
    public void changed() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { version.incrementAndGet(); return; }
        if (TransactionSynchronizationManager.getSynchronizations().stream().anyMatch(s->s instanceof Change)) return;
        TransactionSynchronizationManager.registerSynchronization(new Change());
    }
    private class Change implements TransactionSynchronization {
        @Override public void afterCommit() { version.incrementAndGet(); }
    }
}
