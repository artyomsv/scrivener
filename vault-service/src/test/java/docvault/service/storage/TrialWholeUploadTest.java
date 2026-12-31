package docvault.service.storage;

class TrialWholeUploadTest extends SilentStorageTest {

    @Override
    String fault() {
        return "WHOLE_UPLOAD";
    }
}
