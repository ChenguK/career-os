package com.chengukargbo.careeros.writing;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "writing_checks")
public class WritingCheck {
    public enum Category {
        SPELLING,
        GRAMMAR,
        STYLE,
        READINESS
    }

    public enum State {
        OPEN,
        USER_CHANGED,
        RECHECKED,
        RESOLVED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "writing_revision_id")
    private WritingRevision revision;

    @Column(name = "check_key", nullable = false, length = 100)
    private String key;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Category category;

    @Column(nullable = false, columnDefinition = "text")
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private State state;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    protected WritingCheck() {}

    public WritingCheck(WritingRevision revision, String key, Category category, String message) {
        this.revision = revision;
        this.key = key;
        this.category = category;
        this.message = message;
        state = State.OPEN;
        createdAt = OffsetDateTime.now();
    }

    public void rechecked() {
        state = State.RECHECKED;
    }

    public void resolved() {
        state = State.RESOLVED;
        resolvedAt = OffsetDateTime.now();
    }

    public WritingRevision getRevision() {
        return revision;
    }

    public String getKey() {
        return key;
    }

    public Category getCategory() {
        return category;
    }

    public String getMessage() {
        return message;
    }

    public State getState() {
        return state;
    }
}
