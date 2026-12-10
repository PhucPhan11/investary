package com.investary.research.application;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import com.investary.document.application.DocumentDownload;
import com.investary.document.application.DocumentNotFoundException;
import com.investary.document.application.DocumentService;
import com.investary.document.application.DocumentUploadedEvent;
import com.investary.document.domain.Document;
import com.investary.research.allocation.AllocationPageReader;
import com.investary.research.allocation.AllocationReportParser;
import com.investary.research.allocation.AllocationReportParser.HistoryPoint;
import com.investary.research.allocation.AllocationReportParser.NotAllocation;
import com.investary.research.allocation.AllocationReportParser.ParseResult;
import com.investary.research.allocation.AllocationReportParser.Parsed;
import com.investary.research.allocation.AllocationReportParser.Unparsed;
import com.investary.research.allocation.AllocationStore;
import com.investary.research.allocation.AllocationStore.StoredRecommendation;
import com.investary.research.application.AllocationViews.AllocationOverview;
import com.investary.research.application.AllocationViews.Basis;
import com.investary.research.application.AllocationViews.RecommendationView;
import com.investary.research.application.AllocationViews.RescanResult;
import com.investary.research.application.AllocationViews.WeekView;

/**
 * Brokerage cash / stock allocation recommendations, read deterministically from page 1 of each allocation report in the
 * library (no model call). Values are the brokerage's statement; a report that cannot be read safely stores nothing.
 */
@Service
public class AllocationService {

    private static final Logger log = LoggerFactory.getLogger(AllocationService.class);
    private static final int PAGE_SIZE = 100;

    private final DocumentService documents;
    private final AllocationPageReader reader;
    private final AllocationStore store;

    public AllocationService(DocumentService documents, AllocationPageReader reader, AllocationStore store) {
        this.documents = documents;
        this.reader = reader;
        this.store = store;
    }

    /** Every new PDF (upload, email attachment, downloaded report) is checked; this never fails the upload. */
    @EventListener
    public void onDocumentUploaded(DocumentUploadedEvent event) {
        try {
            extract(event.documentId());
        } catch (RuntimeException e) {
            log.warn("Allocation extraction failed documentId={}", event.documentId(), e);
        }
    }

    public enum Outcome { NOT_ALLOCATION, UNPARSED, STORED }

    /** Reads one document again and replaces (or removes) its stored recommendation. Safe to run again. */
    public Outcome extract(UUID documentId) {
        DocumentDownload download = documents.download(documentId);
        Document document = download.document();
        ParseResult result;
        try (InputStream in = download.content().getInputStream()) {
            result = AllocationReportParser.parse(reader.firstPage(in.readAllBytes()));
        } catch (IOException e) {
            log.debug("Document is not a readable PDF for allocation documentId={}", documentId);
            result = new NotAllocation();
        }
        return switch (result) {
            case Parsed parsed -> {
                store.replace(documentId, document.getBrokerageCompany(), parsed.report());
                log.info("Allocation recommendation stored documentId={} weeks={}", documentId, parsed.report().history().size());
                yield Outcome.STORED;
            }
            case Unparsed unparsed -> {
                store.delete(documentId);
                log.info("Allocation report not readable documentId={} reason={}", documentId, unparsed.reason());
                yield Outcome.UNPARSED;
            }
            case NotAllocation ignored -> {
                store.delete(documentId);
                yield Outcome.NOT_ALLOCATION;
            }
        };
    }

    /** Checks every document in the library (for reports added before this feature, or after a parser change). */
    public RescanResult rescanAll() {
        int scanned = 0;
        int found = 0;
        int unparsed = 0;
        Page<Document> page;
        int index = 0;
        do {
            page = documents.list(PageRequest.of(index++, PAGE_SIZE, Sort.by("id")));
            for (Document document : page) {
                scanned++;
                try {
                    switch (extract(document.getId())) {
                        case STORED -> found++;
                        case UNPARSED -> unparsed++;
                        case NOT_ALLOCATION -> { }
                    }
                } catch (DocumentNotFoundException e) {
                    // Deleted while scanning.
                } catch (RuntimeException e) {
                    log.warn("Allocation rescan failed documentId={}", document.getId(), e);
                    unparsed++;
                }
            }
        } while (page.hasNext());
        log.info("Allocation rescan scanned={} found={} unparsed={}", scanned, found, unparsed);
        return new RescanResult(scanned, found, unparsed);
    }

    /**
     * The newest report and a weekly timeline. A week's own report always wins; weeks without one are filled from the
     * newest report whose history chart covers them, marked {@link Basis#CHART}.
     *
     * @param brokerage brokerage to show; null means the brokerage of the newest report
     */
    public AllocationOverview overview(String brokerage) {
        String wanted = brokerage == null || brokerage.isBlank() ? null : brokerage.strip();
        List<StoredRecommendation> all = store.list(wanted);
        if (all.isEmpty()) {
            return new AllocationOverview(wanted, null, List.of(), 0);
        }
        String shown = wanted != null ? wanted : all.getFirst().brokerage();
        List<StoredRecommendation> reports = all.stream()
                .filter(r -> wanted != null || Objects.equals(r.brokerage(), shown))
                .toList();

        Map<LocalDate, WeekView> weeks = new TreeMap<>(Comparator.reverseOrder());
        for (StoredRecommendation report : reports) {
            weeks.putIfAbsent(report.reportDate(), new WeekView(report.reportDate(), report.stockMin(), report.stockMax(),
                    report.cashMin(), report.cashMax(), Basis.REPORT, report.documentId(), report.reportDate(), report.stance(), false));
        }
        for (StoredRecommendation report : reports) {
            for (HistoryPoint point : report.history()) {
                WeekView current = weeks.get(point.week());
                int min = point.stock().min();
                int max = point.stock().max();
                if (current == null) {
                    weeks.put(point.week(), new WeekView(point.week(), min, max, 100 - max, 100 - min, Basis.CHART, report.documentId(),
                            report.reportDate(), null, false));
                } else if (current.basis() == Basis.REPORT && !current.chartDiffers()
                        && (current.stockMin() != min || current.stockMax() != max)) {
                    weeks.put(point.week(), new WeekView(current.week(), current.stockMin(), current.stockMax(), current.cashMin(),
                            current.cashMax(), Basis.REPORT, current.sourceDocumentId(), current.sourceReportDate(), current.stance(), true));
                }
            }
        }
        return new AllocationOverview(shown, view(reports.getFirst()), new ArrayList<>(weeks.values()), reports.size());
    }

    private static RecommendationView view(StoredRecommendation r) {
        return new RecommendationView(r.documentId(), r.brokerage(), r.reportDate(), r.stance(), r.summary(), r.stockMin(), r.stockMax(),
                r.cashMin(), r.cashMax(), r.vnindexClose(), r.vnindexWeekPct(), r.rsi14());
    }
}
