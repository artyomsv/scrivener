package docvault.service.document;

import docvault.service.session.RequestVault;
import docvault.service.web.ErrorCode;
import docvault.service.web.Page;
import docvault.service.web.PageParams;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;

/** The uploads of the open vault, to read. */
@Singleton
class Uploads {

    private final RequestVault vault;
    private final UploadViews views;

    @Inject
    Uploads(RequestVault vault, UploadViews views) {
        this.vault = vault;
        this.views = views;
    }

    /** The database does not know the state of an upload, so the page is cut here. */
    Page<UploadView> unfinished(PageParams params) {
        List<UploadView> all = vault.with(views::unfinished);
        List<UploadView> page = all.stream().skip(params.offset()).limit(params.limit()).toList();
        return Page.of(params, page, all.size());
    }

    UploadView read(UploadId id) {
        return vault.with((tx, ref, open) ->
                views.find(tx, ref, open, id).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)));
    }
}
