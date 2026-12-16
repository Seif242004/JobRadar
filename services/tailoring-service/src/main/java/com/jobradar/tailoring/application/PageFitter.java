package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvComposer;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.profile.Profile;
import java.util.List;
import java.util.UUID;

/**
 * The page-fit loop: drop the lowest-ranked bullet until the CV fits on one A4 page.
 *
 * <p>Removing a bullet never makes the CV longer (an entry whose last bullet goes loses its heading
 * too), so "drop from the end until it fits" keeps the longest fitting prefix of the ranked list.
 * That prefix is found by binary search over its length: about six renders for 40 bullets instead
 * of up to 40, which matters when each render is a Typst process.
 */
public class PageFitter {

    /**
     * @param bulletIds the bullets on the page, in rank order
     * @param dropped   how many ranked bullets did not fit
     */
    public record Fitted(RenderedPdf pdf, CvDocument document, List<UUID> bulletIds, int dropped) {}

    private final PdfRenderer renderer;

    public PageFitter(PdfRenderer renderer) {
        this.renderer = renderer;
    }

    /**
     * @param rankedIds validated bullet IDs, most relevant first
     * @param headline  the line under the name, or null
     * @throws CvDoesNotFitException when even the header and the best bullet overflow one page
     */
    public Fitted fit(Profile profile, List<UUID> rankedIds, String headline) {
        List<UUID> ranked = List.copyOf(rankedIds);
        Fitted all = attempt(profile, ranked, headline, ranked.size());
        if (all.pdf().pages() == 1) {
            return all;
        }
        Fitted best = null;
        int low = ranked.isEmpty() ? 0 : 1;
        int high = ranked.size() - 1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            Fitted candidate = attempt(profile, ranked, headline, middle);
            if (candidate.pdf().pages() == 1) {
                best = candidate;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        if (best == null) {
            throw new CvDoesNotFitException("The CV does not fit on one page even with a single bullet; "
                    + "shorten the header (education, links) in your profile");
        }
        return best;
    }

    private Fitted attempt(Profile profile, List<UUID> ranked, String headline, int keep) {
        CvDocument document = CvComposer.compose(profile, ranked.subList(0, keep), headline);
        RenderedPdf pdf = renderer.render(document);
        return new Fitted(pdf, document, document.bulletIds(), ranked.size() - document.bulletIds().size());
    }
}
