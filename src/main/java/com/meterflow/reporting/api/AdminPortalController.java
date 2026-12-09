package com.meterflow.reporting.api;

import com.meterflow.reporting.application.UiSessionContextService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.UUID;

/**
 * Server-rendered Admin Dashboard MVC routes enforced strictly against VIEWER / unauthorized users.
 */
@Controller
@RequestMapping("/admin")
public class AdminPortalController {

    private final UiSessionContextService sessionContextService;

    public AdminPortalController(UiSessionContextService sessionContextService) {
        this.sessionContextService = sessionContextService;
    }

    @GetMapping({"", "/", "/overview"})
    public String overview(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "overview", "Overview", "admin/overview", model);
    }

    @GetMapping("/customers")
    public String customers(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "customers", "Customers", "admin/customers", model);
    }

    @GetMapping("/customers/{customerId}")
    public String customerDetail(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @PathVariable UUID customerId,
            Model model
    ) {
        model.addAttribute("targetCustomerId", customerId.toString());
        return renderAdminPage(session, orgId, customerId, "customers", "Customer 360", "admin/customer-detail", model);
    }

    @GetMapping("/metrics")
    public String metrics(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "metrics", "Metrics Catalogue", "admin/metrics", model);
    }

    @GetMapping("/usage-events")
    public String usageEvents(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "usage-events", "Usage Events", "admin/usage-events", model);
    }

    @GetMapping("/aggregations")
    public String aggregations(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "aggregations", "Aggregations", "admin/aggregations", model);
    }

    @GetMapping("/pricing-plans")
    public String pricingPlans(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "pricing-plans", "Pricing Plans", "admin/pricing-plans", model);
    }

    @GetMapping("/pricing-plans/{planId}")
    public String pricingPlanDetail(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @PathVariable UUID planId,
            Model model
    ) {
        model.addAttribute("targetPlanId", planId.toString());
        return renderAdminPage(session, orgId, null, "pricing-plans", "Pricing Plan Versions", "admin/pricing-plan-detail", model);
    }

    @GetMapping("/subscriptions")
    public String subscriptions(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "subscriptions", "Subscriptions", "admin/subscriptions", model);
    }

    @GetMapping("/subscriptions/{subscriptionId}")
    public String subscriptionDetail(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @PathVariable UUID subscriptionId,
            Model model
    ) {
        model.addAttribute("targetSubscriptionId", subscriptionId.toString());
        return renderAdminPage(session, orgId, null, "subscriptions", "Subscription Detail", "admin/subscription-detail", model);
    }

    @GetMapping("/billing-runs")
    public String billingRuns(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "billing-runs", "Billing Runs", "admin/billing-runs", model);
    }

    @GetMapping("/invoices")
    public String invoices(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "invoices", "Invoices", "admin/invoices", model);
    }

    @GetMapping("/invoices/{invoiceId}")
    public String invoiceDetail(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @PathVariable UUID invoiceId,
            Model model
    ) {
        model.addAttribute("targetInvoiceId", invoiceId.toString());
        return renderAdminPage(session, orgId, null, "invoices", "Invoice Detail", "admin/invoice-detail", model);
    }

    @GetMapping("/credits")
    public String credits(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "credits", "Credits & Corrections", "admin/credits", model);
    }

    @GetMapping("/payments")
    public String payments(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "payments", "Payments", "admin/payments", model);
    }

    @GetMapping("/dunning")
    public String dunning(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "dunning", "Dunning & Standing", "admin/dunning", model);
    }

    @GetMapping("/webhooks")
    public String webhooks(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "webhooks", "Webhooks", "admin/webhooks", model);
    }

    @GetMapping("/simulator")
    public String simulator(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "simulator", "Pricing Simulator", "admin/simulator", model);
    }

    @GetMapping("/reports")
    public String reports(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "reports", "Reports", "admin/reports", model);
    }

    @GetMapping("/settings")
    public String settings(HttpSession session, @RequestParam(required = false) String orgId, Model model) {
        return renderAdminPage(session, orgId, null, "settings", "Organization Settings", "admin/settings", model);
    }

    private String renderAdminPage(
            HttpSession session,
            String orgId,
            UUID customerId,
            String navKey,
            String pageTitle,
            String viewName,
            Model model
    ) {
        var ctx = sessionContextService.requireAdminWorkspace(session, orgId, customerId);
        model.addAttribute("ctx", ctx);
        model.addAttribute("workspace", "ADMIN");
        model.addAttribute("navKey", navKey);
        model.addAttribute("pageTitle", pageTitle);
        return viewName;
    }
}
