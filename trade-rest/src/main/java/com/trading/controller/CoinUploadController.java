package com.trading.controller;

import java.util.Set;
import com.trading.dto.MutualFundTxnDto;
import com.trading.dto.PagedResponse;
import com.trading.model.coin.CoinUploadFile;
import com.trading.model.coin.CoinUploadRow;
import com.trading.repository.CoinUploadRepository;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.repository.PageRequest;
import com.trading.security.AccountPrincipal;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
@RequestMapping("/api/coin-uploads")
public class CoinUploadController {
    private final CoinUploadRepository uploads;
    private final MutualFundTxnRepository transactions;

    public CoinUploadController(CoinUploadRepository uploads, MutualFundTxnRepository transactions) {
        this.uploads = uploads;
        this.transactions = transactions;
    }
    private long owner() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountPrincipal principal))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Login required");
        return principal.getId();
    }
    @GetMapping
    public PagedResponse<CoinUploadFile> files(@RequestParam(defaultValue = "0") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageRequest paging = PageRequest.of(page, size);
        long owner = owner();
        return PagedResponse.of(uploads.findAll(owner, paging), paging, uploads.count(owner));
    }
    @GetMapping("/{id}")
    public CoinUploadFile file(@PathVariable @Positive long id) { return uploads.find(owner(), id); }

    @GetMapping("/{id}/rows")
    public PagedResponse<CoinUploadRow> rows(@PathVariable @Positive long id,
            @RequestParam(required = false) String outcome,
            @RequestParam(defaultValue = "0") long page, @RequestParam(defaultValue = "20") long size) {
        if (outcome != null && !Set.of("POSTED", "IGNORED_PROCESSING", "DUPLICATE_SKIPPED").contains(outcome))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown row outcome");
        PageRequest paging = PageRequest.of(page, size);
        long owner = owner();
        return PagedResponse.of(uploads.rows(owner, id, outcome, paging), paging, uploads.countRows(owner, id, outcome));
    }
    @GetMapping("/{id}/transactions")
    public PagedResponse<MutualFundTxnDto> transactions(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") long page, @RequestParam(defaultValue = "20") long size) {
        PageRequest paging = PageRequest.of(page, size);
        CoinUploadFile file = uploads.find(owner(), id);
        if (!file.isDetailsAvailable()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Transaction history is unavailable for this upload.");
        return PagedResponse.of(transactions.findByUploadId(id, paging).stream().map(MutualFundTxnDto::from).toList(),
                paging, transactions.countByUploadId(id));
    }
    @PostMapping("/{id}/undo")
    public CoinUploadFile undo(@PathVariable @Positive long id) { return uploads.undo(owner(), id); }
}
