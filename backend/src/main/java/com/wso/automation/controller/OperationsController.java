package com.wso.automation.controller;

import com.wso.automation.config.Settings;
import com.wso.automation.dto.Views.*;
import com.wso.automation.mapper.TicketViews;
import com.wso.automation.model.Records.*;
import com.wso.automation.service.*;
import com.wso.automation.service.approval.ApprovalService;
import com.wso.automation.service.queue.TicketDispatch;
import java.io.IOException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class OperationsController {
    private final TicketQueries queries;
    private final TicketDispatch dispatch;
    private final ApprovalService approvals;
    private final Reports reports;
    private final Settings settings;

    public OperationsController(TicketQueries queries, TicketDispatch dispatch, ApprovalService approvals,
        Reports reports, Settings settings) {
        this.queries = queries;
        this.dispatch = dispatch;
        this.approvals = approvals;
        this.reports = reports;
        this.settings = settings;
    }

    @GetMapping("/auth/config")
    public Map<String, String> authConfig() {
        return Map.of("mode", settings.mode(), "issuer", settings.local() ? "" : settings.issuer(), "clientId", settings.local() ? "" : settings.oidcClientId());
    }

    @GetMapping("/auth/me")
    public Account account(Authentication user) {
        return new Account(user.getName(), user.getAuthorities().stream().map(authority ->
            authority.getAuthority().replaceFirst("^ROLE_", "")).toList(), settings.mode(), settings.approvalsEnabled());
    }

    @GetMapping("/configuration")
    public ApplicationConfiguration configuration() {
        return queries.configuration();
    }

    public record TargetUpdate(@NotNull @Min(30) @Max(3600) Long processingTargetSeconds) {}

    @PutMapping("/configuration")
    public ApplicationConfiguration updateConfiguration(@Valid @RequestBody TargetUpdate request, Authentication user) {
        return queries.updateTarget(request.processingTargetSeconds(), user.getName());
    }

    @GetMapping("/dashboard/summary")
    public Summary summary() { return queries.summary(); }

    @GetMapping("/dashboard/activity")
    public List<Row> activity() { return queries.recent().stream().limit(10).map(TicketViews::row).toList(); }

    @GetMapping("/tickets")
    public Page<Row> tickets(@ModelAttribute TicketFilter filter, @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "20") int size) {
        Page<Ticket> result = TicketQueries.page(queries.filtered(filter), page, size);
        return new Page<>(result.items().stream().map(TicketViews::row).toList(), result.total(), page, size);
    }

    @GetMapping("/tickets/{id}")
    public Detail details(@PathVariable String id, Authentication user) {
        boolean operator = user.getAuthorities().stream()
            .anyMatch(authority -> Set.of("ROLE_OPERATOR", "ROLE_ADMIN").contains(authority.getAuthority()));
        return TicketViews.detail(queries.find(id), operator);
    }

    @GetMapping("/tickets/{id}/investigation")
    public Optional<Investigation> investigation(@PathVariable String id) {
        return Optional.ofNullable(queries.find(id).investigation);
    }

    @GetMapping("/tickets/{id}/history")
    public List<TicketProcessingHistory> history(@PathVariable String id) { return queries.find(id).history; }

    @PostMapping("/tickets/{id}/retry")
    public ResponseEntity<Void> retry(@PathVariable String id, Authentication user) {
        queries.find(id);
        dispatch.retry(id, user.getName());
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/approvals")
    public List<ApprovalView> approvals() { return approvals.list(); }

    @GetMapping("/approvals/{id}")
    public ApprovalView approval(@PathVariable UUID id) { return approvals.find(id); }

    @PostMapping("/approvals/propose/{id}")
    public ApprovalView propose(@PathVariable String id, Authentication user) {
        return approvals.create(id, user.getName());
    }

    @PostMapping("/approvals/{id}/approve")
    public ApprovalView approve(@PathVariable UUID id, Authentication user) { return approvals.decide(id, true, user.getName()); }

    @PostMapping("/approvals/{id}/reject")
    public ApprovalView reject(@PathVariable UUID id, Authentication user) { return approvals.decide(id, false, user.getName()); }

    @GetMapping("/audit-logs")
    public Page<AuditLog> audit(@ModelAttribute AuditFilter filter, @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return TicketQueries.page(queries.audit(filter), page, size);
    }

    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> export(@ModelAttribute TicketFilter filter, @RequestParam(defaultValue = "csv") String format)
        throws IOException {
        byte[] file = reports.export(filter, format);
        String type = format.equals("csv") ? "text/csv;charset=UTF-8"
            : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("wso-tickets." + format)
                .build().toString()).body(file);
    }
}
