package com.whut.training.cache;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.EnumSet;
import java.util.concurrent.atomic.AtomicLongArray;

/** Single-instance revisions. Old concurrent loads can only populate their original revision. */
@Component
public final class CacheRevisions {
    public enum Region { RANKING, TAGS, HOME }

    private final AtomicLongArray revisions = new AtomicLongArray(Region.values().length);

    public long current(Region region) {
        return revisions.get(region.ordinal());
    }

    public void rankingChanged() {
        changed(Region.RANKING, Region.HOME);
    }

    public void catalogChanged() {
        // A homepage which reported the problem pool as initializing is now stale too.
        changed(Region.TAGS, Region.HOME);
    }

    public void dailyChanged() {
        changed(Region.HOME);
    }

    private void changed(Region first, Region... others) {
        var affected = EnumSet.of(first, others);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            advance(affected);
            return;
        }
        // Spring suspends these callbacks for REQUIRES_NEW. No application ThreadLocal is needed.
        for (var callback : TransactionSynchronizationManager.getSynchronizations()) {
            if (callback instanceof Pending pending && pending.owner == this) {
                pending.regions.addAll(affected);
                return;
            }
        }
        TransactionSynchronizationManager.registerSynchronization(new Pending(this, affected));
    }

    private void advance(EnumSet<Region> regions) {
        regions.forEach(region -> revisions.incrementAndGet(region.ordinal()));
    }

    private static final class Pending implements TransactionSynchronization {
        private final CacheRevisions owner;
        private final EnumSet<Region> regions;

        private Pending(CacheRevisions owner, EnumSet<Region> regions) {
            this.owner = owner;
            this.regions = regions;
        }

        @Override public void afterCompletion(int status) {
            // Invalidate conservatively on unknown outcomes; a definite rollback has no visible changes.
            if (status != STATUS_ROLLED_BACK) owner.advance(regions);
        }
    }
}
