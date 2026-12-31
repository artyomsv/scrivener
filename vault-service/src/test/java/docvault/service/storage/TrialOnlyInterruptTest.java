package docvault.service.storage;

class TrialOnlyInterruptTest extends SilentStorageTest {

    @Override
    String fault() {
        return "ONLY_INTERRUPT";
    }
}
