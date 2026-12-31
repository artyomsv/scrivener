package docvault.service.storage;

class TrialNoWatchTest extends SilentStorageTest {

    @Override
    String fault() {
        return "NO_WATCH";
    }
}
