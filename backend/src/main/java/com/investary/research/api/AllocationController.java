package com.investary.research.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.investary.research.application.AllocationService;
import com.investary.research.application.AllocationViews.AllocationOverview;
import com.investary.research.application.AllocationViews.RescanResult;

/**
 * Brokerage cash / stock allocation recommendations read from weekly allocation reports. The values are the brokerage's
 * statement (third-party opinion), never Investary advice. {@code /rescan} is local-only (see {@code LocalOnlyRequestFilter}).
 */
@RestController
@RequestMapping("/api/v1/allocations")
public class AllocationController {

    private final AllocationService allocations;

    public AllocationController(AllocationService allocations) {
        this.allocations = allocations;
    }

    @GetMapping
    public AllocationOverview overview(@RequestParam(required = false) String brokerage) {
        return allocations.overview(brokerage);
    }

    /** Reads every library document again; for reports added before this feature or after a parser change. */
    @PostMapping("/rescan")
    public RescanResult rescan() {
        return allocations.rescanAll();
    }
}
