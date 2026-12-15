package com.nimbus.saas.web;

import com.nimbus.saas.service.CustomerService;
import com.nimbus.saas.service.InvoiceService;
import com.nimbus.saas.web.dto.CustomerDtos.CustomerDetail;
import com.nimbus.saas.web.dto.CustomerDtos.CustomerRequest;
import com.nimbus.saas.web.dto.CustomerDtos.CustomerView;
import com.nimbus.saas.web.dto.CustomerDtos.InvoiceRequest;
import com.nimbus.saas.web.dto.CustomerDtos.InvoiceView;
import com.nimbus.saas.web.dto.CustomerDtos.SubscriptionRequest;
import com.nimbus.saas.web.dto.CustomerDtos.SubscriptionView;
import com.nimbus.saas.web.dto.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Customers, subscriptions & invoices")
@SecurityRequirement(name = "bearer")
public class CustomerController {
    private final CustomerService customers;
    private final InvoiceService invoices;

    public CustomerController(CustomerService customers, InvoiceService invoices) {
        this.customers = customers;
        this.invoices = invoices;
    }

    public record StatusChange(@NotBlank String status) {}

    @GetMapping("/api/customers")
    @PreAuthorize("hasAuthority('CUSTOMERS_READ')")
    @Operation(summary = "Search customers (q matches name, email, company); sort=field[,asc|desc]")
    public PageResponse<CustomerView> search(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) String country, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String sort) {
        return customers.search(q, status, country, page, size, sort);
    }

    @GetMapping("/api/customers/{id}")
    @PreAuthorize("hasAuthority('CUSTOMERS_READ')")
    public CustomerDetail detail(@PathVariable UUID id) {
        return customers.detail(id);
    }

    @PostMapping("/api/customers")
    @PreAuthorize("hasAuthority('CUSTOMERS_WRITE')")
    public ResponseEntity<CustomerView> create(@Valid @RequestBody CustomerRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(customers.create(body));
    }

    @PutMapping("/api/customers/{id}")
    @PreAuthorize("hasAuthority('CUSTOMERS_WRITE')")
    public CustomerView update(@PathVariable UUID id, @Valid @RequestBody CustomerRequest body) {
        return customers.update(id, body);
    }

    @DeleteMapping("/api/customers/{id}")
    @PreAuthorize("hasAuthority('CUSTOMERS_WRITE')")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        customers.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/subscriptions")
    @PreAuthorize("hasAuthority('CUSTOMERS_READ')")
    public PageResponse<SubscriptionView> subscriptions(@RequestParam(required = false) String q,
            @RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String sort) {
        return customers.subscriptions(q, status, page, size, sort);
    }

    @PostMapping("/api/subscriptions")
    @PreAuthorize("hasAuthority('CUSTOMERS_WRITE')")
    public ResponseEntity<SubscriptionView> createSubscription(@Valid @RequestBody SubscriptionRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(customers.createSubscription(body));
    }

    @PatchMapping("/api/subscriptions/{id}")
    @PreAuthorize("hasAuthority('CUSTOMERS_WRITE')")
    @Operation(summary = "Change status (ACTIVE, PAST_DUE, TRIALING, CANCELED)")
    public SubscriptionView changeSubscription(@PathVariable UUID id, @Valid @RequestBody StatusChange body) {
        return customers.changeSubscriptionStatus(id, body.status());
    }

    @GetMapping("/api/invoices")
    @PreAuthorize("hasAuthority('INVOICES_READ')")
    @Operation(summary = "Search invoices; status may also be OVERDUE (open and past due)")
    public PageResponse<InvoiceView> invoices(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID customerId, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String sort) {
        return invoices.search(q, status, customerId, page, size, sort);
    }

    @PostMapping("/api/invoices")
    @PreAuthorize("hasAuthority('INVOICES_WRITE')")
    public ResponseEntity<InvoiceView> createInvoice(@Valid @RequestBody InvoiceRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invoices.create(body));
    }

    @PostMapping("/api/invoices/{id}/pay")
    @PreAuthorize("hasAuthority('INVOICES_WRITE')")
    public InvoiceView markPaid(@PathVariable UUID id) {
        return invoices.markPaid(id);
    }

    @PostMapping("/api/invoices/{id}/void")
    @PreAuthorize("hasAuthority('INVOICES_WRITE')")
    public InvoiceView markVoid(@PathVariable UUID id) {
        return invoices.markVoid(id);
    }
}
