package vn.edu.fpt.beefcare.domain;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * PUBLIC resolution version plus its optional 1:0..1 owner acknowledgment and CS review (D97).
 * The resolution fields remain immutable after creation; a later resolution creates a new row.
 */
@Entity @Table(name="ticket_resolution",uniqueConstraints=@UniqueConstraint(name="uq_ticket_resolution_version",columnNames={"ticket_id","version_no"}))
public class TicketResolution {
    @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="sequenceGenerator") @SequenceGenerator(name="sequenceGenerator") public Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="ticket_id",nullable=false,updatable=false) public SupportTicket ticket;
    @Column(name="version_no",nullable=false,updatable=false) public Integer versionNo;
    @Column(name="content",length=3000,nullable=false,updatable=false) public String content;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="resolved_by_id",nullable=false,updatable=false) public AppUser resolvedBy;
    @Column(name="resolved_at",nullable=false,updatable=false) public Instant resolvedAt;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="acknowledged_by_id") public AppUser acknowledgedBy;
    @Column(name="confirmed_at") public Instant confirmedAt;
    @Column(name="ack_comment",length=1000) public String ackComment;
    @Column(name="ack_status",length=30) public String ackStatus;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="reviewed_by_id") public AppUser reviewedBy;
    @Column(name="reviewed_at") public Instant reviewedAt;
}
