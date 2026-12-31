package docvault.service.storage;

class TrialWatchStaysTest extends SilentStorageTest {

    @Override
    String fault() {
        return "WATCH_STAYS";
    }
}
