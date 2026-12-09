package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.service.dto.SupportDtos;

/** FE-20 Policy B: customer acknowledgment and specialist work never imply ticket closure. */
@Service
@Transactional
public class SupportTicketCommandService {
    static final String INTERNAL_CANCEL_ON_TICKET_CLOSE_REASON = "Hiện không có chăm sóc khách hàng hỗ trợ yêu cầu này.";
    private static final Set<String> CATEGORIES = Set.of("ACCOUNT_ACCESS", "PAYMENT", "FARM_SERVICE", "SYSTEM_USAGE", "OTHER");
    private static final Set<String> FARM_REQUIRED_CATEGORIES = Set.of("PAYMENT", "FARM_SERVICE");
    private static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH");
    private final EntityManager em;
    private final FarmAccessService accounts;
    private final PlatformAccessService platform;
    private final FarmClock clock;
    private final AuditService audit;
    private final OutboxService outbox;
    private final NotificationService notifications;
    private final MailService mail;
    private final SupportTicketNotificationRecipientResolver notificationRecipients;

    public SupportTicketCommandService(EntityManager em, FarmAccessService accounts, PlatformAccessService platform,
        FarmClock clock, AuditService audit, OutboxService outbox, NotificationService notifications, MailService mail,
        SupportTicketNotificationRecipientResolver notificationRecipients) {
        this.em = em; this.accounts = accounts; this.platform = platform; this.clock = clock;
        this.audit = audit; this.outbox = outbox; this.notifications = notifications; this.mail = mail; this.notificationRecipients = notificationRecipients;
    }

    public SupportDtos.Ticket create(SupportDtos.Create r) {
        AppUser actor = requireOwner();
        if (!CATEGORIES.contains(r.category())) throw DomainException.invalid("category");
        if (FARM_REQUIRED_CATEGORIES.contains(r.category()) && !"FARM".equals(r.scope())) throw DomainException.invalid("scope");
        if ("ACCOUNT_ACCESS".equals(r.category()) && !"ACCOUNT".equals(r.scope())) throw DomainException.invalid("scope");
        Farm farm = null;
        if ("FARM".equals(r.scope())) {
            if (r.farmId() == null) throw DomainException.required("farmId");
            // Owner help remains accessible for pending, expired and suspended farm services.
            farm = accounts.require(r.farmId(), FarmAction.VIEW_FARM_INFORMATION).farm();
        } else if (!"ACCOUNT".equals(r.scope()) || r.farmId() != null) throw DomainException.invalid("scope");
        SupportTicket t = new SupportTicket();
        t.setRequester(actor); t.setFarm(farm); t.setCategory(r.category()); t.setPriority("NORMAL");
        t.setSubject(text(r.subject(), 150, "subject")); t.setStatus("OPEN");
        t.setCreatedAt(clock.now()); t.setUpdatedAt(clock.now()); em.persist(t); em.flush();
        t.setCode("TK-%04d".formatted(t.getId()));
        message(t, actor, "OWNER", "DESCRIPTION", "PUBLIC", text(r.description(), 3000, "description"));
        history(t, actor, "CREATED", null, null, Map.of());
        changed(t, actor, "SUPPORT_CREATE"); notifyCs(t, "created");
        return view(t, false, actor);
    }

    @Transactional(readOnly = true)
    public SupportDtos.Page mine(String q, String category, String tab, Instant from, Instant to, int page, int size) {
        AppUser actor = requireOwner();
        List<SupportTicket> all = em.createQuery("select t from SupportTicket t where t.requester.id=:u order by t.updatedAt desc,t.id desc", SupportTicket.class)
            .setParameter("u", actor.getId()).getResultList();
        return page(all, q, category, tab, from, to, page, size, false, actor, null, null, null);
    }

    @Transactional(readOnly = true)
    public SupportDtos.Page queue(String q, String category, String tab, Instant from, Instant to, int page, int size,
        Long farmId, String priority, String assignment) {
        AppUser actor = platform.requireRole(PlatformRole.CS).user();
        List<SupportTicket> all = em.createQuery("select t from SupportTicket t order by t.updatedAt desc,t.id desc", SupportTicket.class).getResultList();
        return page(all, q, category, tab, from, to, page, size, true, actor, farmId, priority, assignment);
    }

    @Transactional(readOnly = true)
    public SupportDtos.Ticket get(Long id, boolean cs) {
        AppUser actor = cs ? platform.requireRole(PlatformRole.CS).user() : requireOwner();
        SupportTicket t = find(id, false);
        if (!cs) requester(t, actor);
        return view(t, cs, actor);
    }

    public SupportDtos.MessagePage messages(Long id, Long beforeId, int size, boolean cs) {
        AppUser actor = cs ? platform.requireRole(PlatformRole.CS).user() : requireOwner();
        SupportTicket ticket = find(id, false);
        if (!cs) requester(ticket, actor);
        return messagePage(ticket, beforeId, size, cs);
    }

    /** Also called inside the idempotency transaction before a cached assigned-CS command can be returned. */
    public void requireAssigned(Long id) { assigned(find(id, true)); }
    public void requireRequester(Long id) { requester(find(id, true), requireOwner()); }

    public SupportDtos.Ticket reply(Long id, SupportDtos.Reply r, boolean cs, boolean internalNote) {
        SupportTicket t = find(id, true);
        AppUser actor = cs ? assigned(t) : requireOwner();
        if (!cs) requester(t, actor);
        writable(t); VersionGuard.requireExpected(t.getVersion(), r.expectedVersion());
        if (internalNote && !cs) throw DomainException.forbidden(MessageCodes.COM_01);
        String prior = t.getStatus();
        message(t, actor, cs ? "CS" : "OWNER", internalNote ? "NOTE" : "REPLY", internalNote ? "CS_ONLY" : "PUBLIC", text(r.content(), 3000, "content"));
        if (!cs && "WAITING_CUSTOMER".equals(prior)) t.setStatus("IN_PROGRESS");
        history(t, actor, internalNote ? "INTERNAL_NOTE" : "PUBLIC_REPLY", prior, null, Map.of());
        changed(t, actor, internalNote ? "SUPPORT_NOTE" : "SUPPORT_REPLY");
        if (!internalNote) { if (cs) notifyOwner(t, "reply"); else notifyCs(t, "reply"); }
        return view(t, cs, actor);
    }

    public SupportDtos.Ticket process(Long id, SupportDtos.Processing r) {
        AppUser actor = platform.requireRole(PlatformRole.CS).user();
        SupportTicket t = find(id, true); writable(t);
        VersionGuard.requireExpected(t.getVersion(), r.expectedVersion());
        String prior = t.getStatus();
        if ("CLAIM".equals(r.action())) {
            if (available(t.getAssignedCs(), PlatformRole.CS)) throw DomainException.conflict(MessageCodes.COM_05);
            t.setAssignedCs(actor);
            if ("OPEN".equals(prior)) t.setStatus("IN_PROGRESS");
        } else {
            assigned(t);
            switch (r.action()) {
                case "HANDOVER" -> {
                    text(r.reason(), 1000, "reason"); AppUser next = staff(r.recipientId(), PlatformRole.CS);
                    if (next.equals(actor)) throw DomainException.invalid("recipientId");
                    t.setAssignedCs(next);
                }
                case "RELEASE" -> {
                    text(r.reason(), 1000, "reason");
                    // Returning a ticket to the queue also invalidates any specialist requests
                    // owned by the current CS; a new assignee must start a fresh request.
                    cancelOpenInternalRequestsForClose(t, actor);
                    t.setAssignedCs(null);
                }
                case "CLASSIFY" -> {
                    if (r.category() == null && r.priority() == null) throw DomainException.required("classification");
                    if (r.category() != null) { if (!CATEGORIES.contains(r.category())) throw DomainException.invalid("category"); t.setCategory(r.category()); }
                    if (r.priority() != null) { if (!PRIORITIES.contains(r.priority())) throw DomainException.invalid("priority"); t.setPriority(r.priority()); }
                }
                case "ASK_CUSTOMER" -> {
                    if (!Set.of("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER").contains(prior)) throw DomainException.conflict(MessageCodes.COM_05);
                    message(t, actor, "CS", "QUESTION", "PUBLIC", text(r.question(), 3000, "question"));
                    t.setStatus("WAITING_CUSTOMER");
                }
                default -> throw DomainException.invalid("action");
            }
        }
        // D34: one audit code per operation, so SCR-51 can tell assignment (CLAIM, HANDOVER, RELEASE) from status changes
        history(t, actor, r.action(), prior, r.reason(), Map.of()); changed(t, actor, "SUPPORT_" + r.action(), prior);
        notifyOwner(t, "process"); notifyCs(t, "process");
        return view(t, true, actor);
    }

    public SupportDtos.Ticket resolve(Long id, SupportDtos.Resolution r) {
        SupportTicket t = find(id, true); AppUser actor = assigned(t); writable(t);
        VersionGuard.requireExpected(t.getVersion(), r.expectedVersion());
        if (!Set.of("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER").contains(t.getStatus())) throw DomainException.conflict(MessageCodes.COM_05);
        requireNoOpenRequest(t); String prior = t.getStatus(); supersedeAcknowledgments(t);
        TicketResolution resolution = new TicketResolution(); resolution.ticket = t;
        resolution.versionNo = t.getLatestResolutionVersion() + 1; resolution.content = text(r.content(), 3000, "content");
        resolution.resolvedBy = actor; resolution.resolvedAt = clock.now(); em.persist(resolution);
        t.setLatestResolutionVersion(resolution.versionNo); t.setStatus("RESOLVED");
        message(t, actor, "CS", "RESOLUTION", "PUBLIC", resolution.content);
        history(t, actor, "RESOLVED", prior, null, Map.of("resolutionVersion", resolution.versionNo));
        changed(t, actor, "SUPPORT_RESOLVE", prior); notifyOwner(t, "resolved"); return view(t, true, actor);
    }

    public SupportDtos.Ticket acknowledge(Long id, SupportDtos.Acknowledge r) {
        AppUser actor = requireOwner(); SupportTicket t = find(id, true); requester(t, actor);
        if (!Objects.equals(t.getLatestResolutionVersion(), r.resolutionVersion())) throw DomainException.conflict("MSG-FE20-05");
        if (!"RESOLVED".equals(t.getStatus())) throw DomainException.conflict(MessageCodes.COM_05);
        TicketResolution resolution = latestResolution(t);
        ResolutionAcknowledgment existing = acknowledgment(resolution);
        // A repeated confirmation is a successful no-op, including when the displayed ticket version is now old.
        if (existing != null && "EFFECTIVE".equals(existing.status)) return view(t, false, actor);
        VersionGuard.requireExpected(t.getVersion(), r.expectedVersion());
        ResolutionAcknowledgment ack = new ResolutionAcknowledgment(); ack.resolution = resolution;
        ack.requester = actor; ack.confirmedAt = clock.now(); ack.comment = optionalText(r.comment(), 1000, "comment"); em.persist(ack);
        message(t, actor, "OWNER", "ACKNOWLEDGMENT", "PUBLIC", "Đã xác nhận kết quả giải quyết phiên bản " + resolution.versionNo +
            (ack.comment == null ? "." : ": " + ack.comment));
        history(t, actor, "ACKNOWLEDGED", t.getStatus(), null, Map.of("resolutionVersion", resolution.versionNo));
        changed(t, actor, "SUPPORT_ACKNOWLEDGE", t.getStatus()); notifyCs(t, "acknowledged"); return view(t, false, actor);
    }

    public SupportDtos.Ticket reopen(Long id, SupportDtos.Reopen r) {
        AppUser actor = requireOwner(); SupportTicket t = find(id, true); requester(t, actor); writable(t);
        VersionGuard.requireExpected(t.getVersion(), r.expectedVersion());
        if (!"RESOLVED".equals(t.getStatus())) throw DomainException.conflict(MessageCodes.COM_05);
        String reason = text(r.reason(), 1000, "reason"); supersedeAcknowledgments(t); t.setStatus("OPEN");
        if (!available(t.getAssignedCs(), PlatformRole.CS)) t.setAssignedCs(null);
        message(t, actor, "OWNER", "REOPEN", "PUBLIC", reason);
        history(t, actor, "REOPENED", "RESOLVED", reason, Map.of()); changed(t, actor, "SUPPORT_REOPEN", "RESOLVED");
        notifyCs(t, "reopened"); return view(t, false, actor);
    }

    public SupportDtos.Ticket close(Long id, SupportDtos.Close r) {
        SupportTicket t = find(id, true); AppUser actor = assigned(t); writable(t);
        VersionGuard.requireExpected(t.getVersion(), r.expectedVersion());
        if (!"RESOLVED".equals(t.getStatus())) throw DomainException.conflict(MessageCodes.COM_05);
        ResolutionAcknowledgment ack = acknowledgment(latestResolution(t));
        if (ack == null || !"EFFECTIVE".equals(ack.status)) throw DomainException.unprocessable("MSG-FE20-13");
        if (!r.reviewedAcknowledgment()) throw DomainException.unprocessable(MessageCodes.COM_16);
        cancelOpenInternalRequestsForClose(t, actor);
        ack.reviewedBy = actor; ack.reviewedAt = clock.now(); t.setStatus("CLOSED");
        history(t, actor, "CLOSED", "RESOLVED", optionalText(r.note(), 500, "note"),
            Map.of("resolutionVersion", t.getLatestResolutionVersion(), "acknowledgmentId", ack.id));
        changed(t, actor, "SUPPORT_CLOSE", "RESOLVED"); notifyOwner(t, "closed"); return view(t, true, actor);
    }

    /** Called by a scheduled job: loss of staff access returns work to the queue without changing ticket state. */
    public int requeueUnavailable() {
        int count = 0;
        List<SupportTicket> tickets = em.createQuery("select t from SupportTicket t where t.assignedCs is not null and t.status<>'CLOSED' order by t.id", SupportTicket.class)
            .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        for (SupportTicket t : tickets) if (!available(t.getAssignedCs(), PlatformRole.CS)) {
            requeue(t, Map.of("actorType", "SYSTEM")); count++;
        }
        return count;
    }

    /**
     * UC-FE03-08 / 09 step 6, GBR-77 (D32, D33): in the transaction that makes the CS unavailable (account suspended, CS
     * access revoked or changed), every non-CLOSED ticket assigned to them returns to the unassigned queue with its status
     * unchanged; the job above stays as the safety net. {@code cause} is kept in the ticket history.
     */
    public int requeueTicketsOf(AppUser unavailable, String cause) {
        List<SupportTicket> tickets = em.createQuery("select t from SupportTicket t where t.assignedCs.id=:u and t.status<>'CLOSED' order by t.id", SupportTicket.class)
            .setParameter("u", unavailable.getId()).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        for (SupportTicket t : tickets) requeue(t, Map.of("actorType", "SYSTEM", "cause", cause));
        return tickets.size();
    }

    private void requeue(SupportTicket t, Map<String, ?> details) {
        t.setAssignedCs(null); t.setUpdatedAt(clock.now());
        history(t, null, "AUTO_REQUEUE", t.getStatus(), null, details);
        outbox.enqueue(t.getFarm() == null ? null : t.getFarm().getId(), "SUPPORT_REQUEUED", "SupportTicket", t.getId(), Map.of());
        em.flush(); notifyCs(t, "requeued");
    }

    AppUser requireOwner() {
        AppUser actor = accounts.currentActiveUser();
        if (!actor.isOwnerRegistrationCompleted()) throw DomainException.forbidden(MessageCodes.COM_01);
        long platformAccess = em.createQuery(
            "select count(p) from PlatformStaffAccess p where p.user.id=:u and upper(p.status)='ACTIVE'",
            Long.class
        ).setParameter("u", actor.getId()).getSingleResult();
        long memberships = em.createQuery(
            "select count(m) from FarmMembership m where m.user.id=:u",
            Long.class
        ).setParameter("u", actor.getId()).getSingleResult();
        long ownerMemberships = em.createQuery(
            "select count(m) from FarmMembership m where m.user.id=:u and upper(m.status)='ACTIVE' and upper(m.role)='OWNER'",
            Long.class
        ).setParameter("u", actor.getId()).getSingleResult();
        if (platformAccess > 0 || (memberships > 0 && ownerMemberships == 0)) {
            throw DomainException.forbidden(MessageCodes.COM_01);
        }
        return actor;
    }
    SupportTicket find(Long id, boolean lock) {
        SupportTicket t = lock ? em.find(SupportTicket.class, id, LockModeType.PESSIMISTIC_WRITE) : em.find(SupportTicket.class, id);
        if (t == null) throw DomainException.notFound(MessageCodes.COM_08); return t;
    }
    AppUser assigned(SupportTicket t) {
        AppUser actor = platform.requireRole(PlatformRole.CS).user();
        if (t.getAssignedCs() == null || !t.getAssignedCs().equals(actor)) throw DomainException.forbidden("MSG-FE20-09");
        return actor;
    }
    void requester(SupportTicket t, AppUser actor) {
        if (!t.getRequester().equals(actor)) throw DomainException.notFound(MessageCodes.COM_08);
    }
    void writable(SupportTicket t) { if ("CLOSED".equals(t.getStatus())) throw DomainException.conflict("MSG-FE20-06"); }
    boolean available(AppUser user, PlatformRole role) {
        if (user == null || !"ACTIVE".equalsIgnoreCase(user.getAccountStatus())) return false;
        long n = em.createQuery("select count(p) from PlatformStaffAccess p where p.user.id=:u and upper(p.status)='ACTIVE' and upper(p.role)=:r", Long.class)
            .setParameter("u", user.getId()).setParameter("r", role.name()).getSingleResult();
        if (n == 0) return false;
        return em.createQuery("select count(u) from User u where lower(u.email)=:e and u.activated=false", Long.class)
            .setParameter("e", user.getEmail().toLowerCase(Locale.ROOT)).getSingleResult() == 0;
    }
    AppUser staff(Long id, PlatformRole role) {
        AppUser user = id == null ? null : em.find(AppUser.class, id);
        if (!available(user, role)) throw DomainException.notFound(MessageCodes.COM_08); return user;
    }
    void requireNoOpenRequest(SupportTicket t) {
        if (em.createQuery("select count(r) from InternalRequest r where r.ticket.id=:t and r.state in ('OPEN','WAITING_CS')", Long.class)
            .setParameter("t", t.getId()).getSingleResult() != 0) throw DomainException.unprocessable("MSG-FE20-12");
    }

    /** Closing a ticket also closes any still-open specialist requests with the default reason. */
    private void cancelOpenInternalRequestsForClose(SupportTicket t, AppUser actor) {
        List<InternalRequest> requests = em.createQuery(
            "select r from InternalRequest r where r.ticket.id=:t and r.state in ('OPEN','WAITING_CS') order by r.id",
            InternalRequest.class
        ).setParameter("t", t.getId()).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        for (InternalRequest request : requests) {
            String prior = request.getState();
            request.setState("CANCELLED");
            request.setCompletedAt(clock.now());
            em.flush();
            InternalRequestHistory history = new InternalRequestHistory();
            history.setInternalRequest(request);
            history.setActor(actor);
            history.setActorRole("CS");
            history.setEventType("CANCELLED");
            history.setNote(INTERNAL_CANCEL_ON_TICKET_CLOSE_REASON);
            history.setOccurredAt(clock.now());
            history.setRequestVersion(request.getVersion());
            history.setState("CANCELLED");
            history.setOutcome(request.getOutcome());
            em.persist(history);
            changed(t, actor, "SUPPORT_INTERNAL_MANAGE", request, prior);
            notice(request.getRecipient(), t, "internal-cancelled");
        }
    }
    void history(SupportTicket t, AppUser actor, String type, String prior, String reason, Map<String, ?> details) {
        SupportHistory h = new SupportHistory(); h.setTicket(t); h.setActor(actor); h.setEventType(type);
        h.setPriorState(prior); h.setNewState(t.getStatus()); h.setOccurredAt(clock.now()); h.setReason(reason);
        h.setDetails(JsonSupport.toJson(details)); em.persist(h);
    }
    void changed(SupportTicket t, AppUser actor, String action) { changed(t, actor, action, null); }

    /** GBR-86 (D34): ticket status before / after and the CS in charge after the command. */
    void changed(SupportTicket t, AppUser actor, String action, String priorStatus) {
        touch(t);
        audit.log(t.getFarm(), actor, action, "SupportTicket", t.getId(), statusAudit(priorStatus, t.getStatus(), t.getAssignedCs()));
        outbox.enqueue(t.getFarm() == null ? null : t.getFarm().getId(), "SUPPORT_UPDATED", "SupportTicket", t.getId(), Map.of("action", action));
    }

    /** Internal request commands advance the ticket; the audit targets the request itself (SCR-51 "Internal request", D34). */
    void changed(SupportTicket t, AppUser actor, String action, InternalRequest request, String priorState) {
        touch(t);
        audit.log(t.getFarm(), actor, action, "InternalRequest", request.getId(), statusAudit(priorState, request.getState(), request.getRecipient()));
        outbox.enqueue(t.getFarm() == null ? null : t.getFarm().getId(), "SUPPORT_UPDATED", "SupportTicket", t.getId(), Map.of("action", action));
    }

    private void touch(SupportTicket t) {
        Instant now = clock.now();
        // Replies and internal requests must advance the aggregate version even within the same clock tick.
        t.setUpdatedAt(t.getUpdatedAt() != null && !now.isAfter(t.getUpdatedAt()) ? t.getUpdatedAt().plusNanos(1000) : now); em.flush();
    }

    private static Map<String, Object> statusAudit(String before, String after, AppUser assignee) {
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        if (before != null) details.put("statusBefore", before);
        details.put("status", after);
        if (assignee != null) details.put("assignee", assignee.getFullName() == null ? assignee.getEmail() : assignee.getFullName());
        return details;
    }
    private void message(SupportTicket t, AppUser actor, String role, String type, String audience, String content) {
        TicketMessage m = new TicketMessage(); m.setTicket(t); m.setAuthor(actor); m.setAuthorRole(role);
        m.setType(type); m.setAudience(audience); m.setContent(content); m.setCreatedAt(clock.now()); em.persist(m);
    }
    private void supersedeAcknowledgments(SupportTicket t) {
        em.createQuery("select a from ResolutionAcknowledgment a where a.resolution.ticket.id=:t and a.status='EFFECTIVE'", ResolutionAcknowledgment.class)
            .setParameter("t", t.getId()).getResultList().forEach(a -> a.status = "SUPERSEDED");
    }
    private TicketResolution latestResolution(SupportTicket t) {
        return em.createQuery("select r from TicketResolution r where r.ticket.id=:t and r.versionNo=:v", TicketResolution.class)
            .setParameter("t", t.getId()).setParameter("v", t.getLatestResolutionVersion()).getResultStream().findFirst()
            .orElseThrow(() -> DomainException.conflict(MessageCodes.COM_05));
    }
    private ResolutionAcknowledgment acknowledgment(TicketResolution r) {
        return em.createQuery("select a from ResolutionAcknowledgment a where a.resolution.id=:r", ResolutionAcknowledgment.class)
            .setParameter("r", r.id).getResultStream().findFirst().orElse(null);
    }
    private void notifyOwner(SupportTicket t, String event) {
        notice(t.getRequester(), t, event); mail.queueSupportTicketUpdate(t.getId());
    }
    void notifyCs(SupportTicket t, String event) {
        currentCsNotificationRecipients(t).forEach(user -> notice(user, t, event));
    }
    /** Resolves the current CS recipients for a selected JOB-07 support event. */
    List<AppUser> currentCsNotificationRecipients(SupportTicket t) {
        return notificationRecipients.currentCsRecipients(t);
    }
    private void notice(AppUser user, SupportTicket t, String event) {
        notifications.notify(user, "SUPPORT", "SUPPORT_TICKET", t.getId(), "Cập nhật yêu cầu " + t.getCode(),
            "Trạng thái: " + t.getStatus(), "support:" + t.getId() + ":" + event + ":" + t.getVersion());
    }

    private SupportDtos.Page page(List<SupportTicket> all, String q, String category, String tab, Instant from, Instant to,
        int page, int size, boolean cs, AppUser actor, Long farmId, String priority, String assignment) {
        if (page < 0 || page > 100000 || size < 1 || size > 100) throw DomainException.invalid("pagination");
        if (from != null && to != null && to.isBefore(from)) throw DomainException.invalid("period");
        if (category != null && !CATEGORIES.contains(category)) throw DomainException.invalid("category");
        if (priority != null && !PRIORITIES.contains(priority)) throw DomainException.invalid("priority");
        String search = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<SupportTicket> base = all.stream().filter(t -> category == null || category.equals(t.getCategory()))
            .filter(t -> !cs || !"CLOSED".equals(t.getStatus()))
            .filter(t -> farmId == null || t.getFarm() != null && farmId.equals(t.getFarm().getId()))
            .filter(t -> priority == null || priority.equals(t.getPriority()))
            .filter(t -> from == null || t.getUpdatedAt() != null && !t.getUpdatedAt().isBefore(from))
            .filter(t -> to == null || t.getUpdatedAt() != null && !t.getUpdatedAt().isAfter(to))
            .filter(t -> search.isEmpty() || (Objects.toString(t.getCode(), "") + " " + Objects.toString(t.getSubject(), "") +
                (cs ? " " + t.getRequester().getFullName() : "")).toLowerCase(Locale.ROOT).contains(search))
            .filter(t -> assignment == null || switch (assignment) {
                case "UNASSIGNED" -> t.getAssignedCs() == null;
                case "UNAVAILABLE" -> t.getAssignedCs() != null && !available(t.getAssignedCs(), PlatformRole.CS);
                case "MINE" -> actor.equals(t.getAssignedCs());
                default -> throw DomainException.invalid("assignment");
            }).toList();
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String key : List.of("ALL", "IN_PROGRESS", "WAITING", "RESOLVED", "CLOSED", "UNASSIGNED", "MINE"))
            counts.put(key, base.stream().filter(t -> tabMatches(t, key, actor)).count());
        List<SupportTicket> filtered = new ArrayList<>(base.stream().filter(t -> tabMatches(t, tab == null ? "ALL" : tab, actor)).toList());
        // Keep actionable work visible first: unassigned or unavailable tickets must not be buried below tickets already being handled.
        filtered.sort(Comparator.comparingInt((SupportTicket t) -> t.getAssignedCs() == null || !available(t.getAssignedCs(), PlatformRole.CS) ? 0 : 1)
            .thenComparing(SupportTicket::getPriority, Comparator.nullsLast(Comparator.comparingInt(this::priorityRank)))
            .thenComparing(SupportTicket::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(SupportTicket::getId, Comparator.reverseOrder()));
        int start = Math.min(page * size, filtered.size());
        return new SupportDtos.Page(filtered.subList(start, Math.min(start + size, filtered.size())).stream()
            .map(t -> view(t, cs, actor, false)).toList(), filtered.size(), page, size, counts);
    }
    private int priorityRank(String priority) { return "HIGH".equals(priority) ? 0 : "NORMAL".equals(priority) ? 1 : 2; }
    private boolean tabMatches(SupportTicket t, String tab, AppUser actor) {
        return switch (tab) {
            case "ALL" -> true;
            case "IN_PROGRESS" -> Set.of("OPEN", "IN_PROGRESS").contains(t.getStatus());
            case "WAITING" -> "WAITING_CUSTOMER".equals(t.getStatus());
            case "RESOLVED" -> "RESOLVED".equals(t.getStatus()) && waitingForOwnerAcknowledgment(t);
            case "CLOSED" -> "CLOSED".equals(t.getStatus());
            case "UNASSIGNED" -> !"CLOSED".equals(t.getStatus()) && !available(t.getAssignedCs(), PlatformRole.CS);
            case "MINE" -> actor.equals(t.getAssignedCs());
            default -> throw DomainException.invalid("tab");
        };
    }
    private SupportDtos.Ticket view(SupportTicket t, boolean cs, AppUser actor) { return view(t, cs, actor, true); }
    private SupportDtos.Ticket view(SupportTicket t, boolean cs, AppUser actor, boolean detail) {
        boolean assignee = cs && actor.equals(t.getAssignedCs());
        SupportDtos.MessagePage messagePage = detail ? messagePage(t, null, 20, cs) : new SupportDtos.MessagePage(List.of(), null, false);
        // A list row carries only the latest resolution of a RESOLVED ticket, so the Owner list can show
        // "Chờ bạn xác nhận" (SCR-65 #6) without loading the full detail.
        boolean withResolutions = detail || "RESOLVED".equals(t.getStatus());
        var resolutionQuery = em.createQuery("select r from TicketResolution r where r.ticket.id=:t order by r.versionNo desc", TicketResolution.class)
            .setParameter("t", t.getId());
        if (!detail) resolutionQuery.setMaxResults(1);
        List<SupportDtos.ResolutionView> resolutions = withResolutions ? resolutionQuery.getResultList().stream().map(r -> {
                ResolutionAcknowledgment a = acknowledgment(r);
                return new SupportDtos.ResolutionView(r.id, r.versionNo, r.content, r.resolvedBy.getFullName(), r.resolvedAt,
                    a != null && "EFFECTIVE".equals(a.status), a == null ? null : a.confirmedAt, a == null ? null : a.comment, a != null && a.reviewedAt != null);
            }).toList() : List.of();
        List<Map<String, Object>> history = new ArrayList<>();
        if (detail) for (SupportHistory h : em.createQuery("select h from SupportHistory h where h.ticket.id=:t order by h.occurredAt,h.id", SupportHistory.class)
            .setParameter("t", t.getId()).getResultList()) {
            if (h.getEventType().startsWith("IR_") && !assignee || !cs && "INTERNAL_NOTE".equals(h.getEventType())) continue;
            Map<String, Object> row = new LinkedHashMap<>(); row.put("time", h.getOccurredAt()); row.put("status", h.getNewState());
            if (cs) { row.put("event", h.getEventType()); row.put("reason", h.getReason()); row.put("actor", h.getActor() == null ? "SYSTEM" : h.getActor().getFullName()); }
            history.add(row);
        }
        List<SupportDtos.InternalView> requests = assignee && detail ? em.createQuery("select r from InternalRequest r where r.ticket.id=:t order by r.createdAt,r.id", InternalRequest.class)
            .setParameter("t", t.getId()).getResultList().stream().map(this::internalView).toList() : List.of();
        boolean assignedAvailable = available(t.getAssignedCs(), PlatformRole.CS);
        AppUser csUser = t.getAssignedCs();
        Map<String,List<SupportDtos.ContextReference>> contextOptions = new LinkedHashMap<>();
        contextOptions.put("PM", pmContextOptions(t));
        contextOptions.put("SA", List.of(new SupportDtos.ContextReference("ACCOUNT", t.getRequester().getId())));
        return new SupportDtos.Ticket(t.getId(), t.getCode(), t.getSubject(), t.getCategory(), t.getPriority(), t.getStatus(),
            t.getFarm() == null ? null : t.getFarm().getId(), t.getFarm() == null ? null : t.getFarm().getName(),
            t.getRequester().getId(), t.getRequester().getFullName(), csUser == null ? null : csUser.getId(), csUser == null ? null : csUser.getFullName(), assignedAvailable,
            t.getCreatedAt(), t.getUpdatedAt(), t.getVersion(), messagePage.items(), messagePage.nextBeforeId(), messagePage.hasMore(), resolutions, history, requests, contextOptions);
    }

    private SupportDtos.MessagePage messagePage(SupportTicket ticket, Long beforeId, int size, boolean cs) {
        if (size < 1 || size > 100 || beforeId != null && beforeId < 1) throw DomainException.invalid("pagination");
        String query = "select m from TicketMessage m where m.ticket.id=:ticket" +
            (cs ? "" : " and m.audience='PUBLIC'") + (beforeId == null ? "" : " and m.id<:beforeId") + " order by m.id desc";
        var typedQuery = em.createQuery(query, TicketMessage.class).setParameter("ticket", ticket.getId()).setMaxResults(size + 1);
        if (beforeId != null) typedQuery.setParameter("beforeId", beforeId);
        List<TicketMessage> rows = new ArrayList<>(typedQuery.getResultList());
        boolean hasMore = rows.size() > size;
        if (hasMore) rows.removeLast();
        java.util.Collections.reverse(rows);
        List<SupportDtos.Message> items = rows.stream().map(m -> new SupportDtos.Message(
            m.getId(), m.getType(), m.getAudience(), m.getAuthor().getId(), m.getAuthor().getFullName(),
            m.getAuthorRole(), m.getContent(), m.getCreatedAt()
        )).toList();
        Long nextBeforeId = hasMore && !rows.isEmpty() ? rows.getFirst().getId() : null;
        return new SupportDtos.MessagePage(items, nextBeforeId, hasMore);
    }
    private boolean waitingForOwnerAcknowledgment(SupportTicket t) {
        if (!"RESOLVED".equals(t.getStatus())) return false;
        TicketResolution resolution = latestResolution(t);
        ResolutionAcknowledgment ack = acknowledgment(resolution);
        return ack == null || !"EFFECTIVE".equals(ack.status);
    }
    private List<SupportDtos.ContextReference> pmContextOptions(SupportTicket t) {
        if (t.getFarm() == null) return List.of();
        Long farmId = t.getFarm().getId();
        List<SupportDtos.ContextReference> refs = new ArrayList<>();
        refs.add(new SupportDtos.ContextReference("FARM", farmId));
        em.createQuery("select s.id from Subscription s where s.farm.id=:farm order by s.id desc", Long.class)
            .setParameter("farm", farmId).setMaxResults(20).getResultList().forEach(id -> refs.add(new SupportDtos.ContextReference("SUBSCRIPTION", id)));
        em.createQuery("select p.id from Payment p where p.subscription.farm.id=:farm order by p.id desc", Long.class)
            .setParameter("farm", farmId).setMaxResults(20).getResultList().forEach(id -> refs.add(new SupportDtos.ContextReference("PAYMENT", id)));
        em.createQuery("select f.id from ManualFinanceRecord f where f.farm.id=:farm order by f.id desc", Long.class)
            .setParameter("farm", farmId).setMaxResults(20).getResultList().forEach(id -> refs.add(new SupportDtos.ContextReference("FINANCE_RECORD", id)));
        em.createQuery("select s.id from CashReportSnapshot s where s.farm.id=:farm order by s.id desc", Long.class)
            .setParameter("farm", farmId).setMaxResults(20).getResultList().forEach(id -> refs.add(new SupportDtos.ContextReference("FINANCE_SNAPSHOT", id)));
        return refs.stream().map(this::withContextLabel).toList();
    }
    /** The CS view of an internal request: an OPEN request whose recipient is no longer available needs reassignment (D32). */
    SupportDtos.InternalView internalView(InternalRequest r) {
        if (!"OPEN".equalsIgnoreCase(r.getState())) return internalView(r, false);
        PlatformRole role = targetRole(r);
        return internalView(r, role == null || !available(r.getRecipient(), role));
    }

    /** The recipient's own view (SCR-69): the signed-in recipient is available, so nothing needs reassignment. */
    SupportDtos.RecipientInternalView recipientInternalView(InternalRequest r) {
        SupportTicket t = r.getTicket();
        return new SupportDtos.RecipientInternalView(r.getId(), r.getCode(), t.getId(), t.getCode(), t.getSubject(), t.getCategory(), t.getRequester().getFullName(),
            t.getFarm() == null ? null : t.getFarm().getId(), t.getFarm() == null ? null : t.getFarm().getName(),
            r.getTargetRole(), r.getRecipient().getId(), r.getRecipient().getFullName(),
            r.getCreatedBy() == null ? null : r.getCreatedBy().getFullName(), r.getCreatedAt(),
            r.getState(), r.getOutcome(), r.getCompletedAt(), r.getVersion(), false, internalHistory(r),
            r.getQuestion(), r.getResultText());
    }

    private SupportDtos.InternalView internalView(InternalRequest r, boolean needsReassignment) {
        SupportTicket t = r.getTicket();
        return new SupportDtos.InternalView(r.getId(), r.getCode(), t.getId(), t.getCode(), t.getSubject(), t.getCategory(), t.getRequester().getFullName(), t.getFarm() == null ? null : t.getFarm().getId(),
            t.getFarm() == null ? null : t.getFarm().getName(), r.getTargetRole(), r.getRecipient().getId(), r.getRecipient().getFullName(),
            r.getCreatedBy() == null ? null : r.getCreatedBy().getFullName(), r.getCreatedAt(), r.getState(), r.getOutcome(),
            r.getCompletedAt(), r.getVersion(), needsReassignment, internalHistory(r),
            r.getQuestion(), r.getResultText());
    }

    private List<SupportDtos.InternalHistory> internalHistory(InternalRequest r) {
        return em.createQuery(
                "select h from InternalRequestHistory h where h.internalRequest.id=:request order by h.occurredAt,h.id",
                InternalRequestHistory.class
            )
            .setParameter("request", r.getId())
            .getResultList()
            .stream()
            .map(h -> new SupportDtos.InternalHistory(
                h.getId(), h.getEventType(), h.getNote(), h.getActor() == null ? null : h.getActor().getId(),
                h.getActor() == null ? "SYSTEM" : h.getActor().getFullName(), h.getActorRole(), h.getOccurredAt(),
                h.getRequestVersion(), h.getState(), h.getOutcome()
            ))
            .toList();
    }

    private static PlatformRole targetRole(InternalRequest r) {
        try { return PlatformRole.valueOf(r.getTargetRole().trim().toUpperCase(Locale.ROOT)); }
        catch (RuntimeException unknown) { return null; }
    }
    private SupportDtos.ContextReference withContextLabel(SupportDtos.ContextReference ref) {
        if (ref == null || ref.id() == null) return ref;
        String label = switch (ref.type()) {
            case "FARM" -> { Farm farm = em.find(Farm.class, ref.id()); yield farm == null ? null : farm.getName(); }
            case "SUBSCRIPTION" -> "Gói dịch vụ #" + ref.id();
            case "PAYMENT" -> {
                Payment payment = em.find(Payment.class, ref.id());
                yield payment == null || payment.getQuoteRef() == null || payment.getQuoteRef().isBlank()
                    ? "Thanh toán #" + ref.id() : "Thanh toán " + payment.getQuoteRef();
            }
            case "FINANCE_RECORD" -> "Khoản thu chi #" + ref.id();
            case "FINANCE_SNAPSHOT" -> "Bản chốt #" + ref.id();
            case "ACCOUNT" -> "Tài khoản #" + ref.id();
            default -> ref.type() + " #" + ref.id();
        };
        return new SupportDtos.ContextReference(ref.type(), ref.id(), label);
    }
    static String text(String value, int max, String field) {
        if (value == null || value.isBlank()) throw DomainException.required(field);
        String trimmed = value.trim(); if (trimmed.length() > max) throw DomainException.invalid(field); return trimmed;
    }
    static String optionalText(String value, int max, String field) { return value == null || value.isBlank() ? null : text(value, max, field); }
}
