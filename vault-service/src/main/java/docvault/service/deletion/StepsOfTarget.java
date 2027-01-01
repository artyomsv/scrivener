package docvault.service.deletion;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** Gives each task to the steps of its target (docs/spec/02, section 14). */
@Singleton
class StepsOfTarget implements DeletionRun.Steps {

    private final DeletionSteps ofRecords;
    private final AccountSteps ofAccount;

    @Inject
    StepsOfTarget(DeletionSteps ofRecords, AccountSteps ofAccount) {
        this.ofRecords = ofRecords;
        this.ofAccount = ofAccount;
    }

    @Override
    public void run(DeletionTask task) {
        of(task).run(task);
    }

    @Override
    public void runRows(DeletionTask task) {
        of(task).runRows(task);
    }

    private DeletionRun.Steps of(DeletionTask task) {
        return task.target() == DeletionTarget.ACCOUNT ? ofAccount : ofRecords;
    }
}
