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
 * Self-service Customer Portal MVC routes isolated strictly to the active organization.
 */
@Controller
@RequestMapping("/portal")
public class CustomerPortalController {

    private final UiSessionContextService sessionContextService;

    public CustomerPortalController(UiSessionContextService sessionContextService) {
        this.sessionContextService = sessionContextService;
    }

    @GetMapping({"", "/", "/overview"})
    public String overview(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "overview", "Overview", "portal/overview", model);
    }

    @GetMapping("/usage")
    public String usage(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "usage", "Usage & Trends", "portal/usage", model);
    }

    @GetMapping("/spend")
    public String liveSpend(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "spend", "Live Spend", "portal/spend", model);
    }

    @GetMapping("/budgets")
    public String budgets(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "budgets", "Budgets & Alerts", "portal/budgets", model);
    }

    @GetMapping("/subscriptions")
    public String subscriptions(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "subscriptions", "Subscriptions", "portal/subscriptions", model);
    }

    @GetMapping("/invoices")
    public String invoices(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "invoices", "Invoices", "portal/invoices", model);
    }

    @GetMapping("/invoices/{invoiceId}")
    public String invoiceDetail(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            @PathVariable UUID invoiceId,
            Model model
    ) {
        model.addAttribute("targetInvoiceId", invoiceId.toString());
        return renderPortalPage(session, orgId, customerId, "invoices", "Invoice Detail", "portal/invoice-detail", model);
    }

    @GetMapping("/payments")
    public String payments(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "payments", "Payments", "portal/payments", model);
    }

    @GetMapping("/credits")
    public String credits(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "credits", "Credits", "portal/credits", model);
    }

    @GetMapping("/webhooks")
    public String webhooks(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "webhooks", "Webhooks", "portal/webhooks", model);
    }

    @GetMapping("/notifications")
    public String notifications(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "notifications", "Notifications", "portal/notifications", model);
    }

    @GetMapping("/settings")
    public String settings(
            HttpSession session,
            @RequestParam(required = false) String orgId,
            @RequestParam(required = false) UUID customerId,
            Model model
    ) {
        return renderPortalPage(session, orgId, customerId, "settings", "Account Settings", "portal/settings", model);
    }

    private String renderPortalPage(
            HttpSession session,
            String orgId,
            UUID customerId,
            String navKey,
            String pageTitle,
            String viewName,
            Model model
    ) {
        var ctx = sessionContextService.requireCustomerWorkspace(session, orgId, customerId);
        model.addAttribute("ctx", ctx);
        model.addAttribute("workspace", "PORTAL");
        model.addAttribute("navKey", navKey);
        model.addAttribute("pageTitle", pageTitle);
        return viewName;
    }
}
