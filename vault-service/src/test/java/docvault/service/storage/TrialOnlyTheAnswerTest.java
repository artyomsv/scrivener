package docvault.service.storage;

class TrialOnlyTheAnswerTest extends SilentStorageTest {

    @Override
    String fault() {
        return "ONLY_THE_ANSWER";
    }
}
