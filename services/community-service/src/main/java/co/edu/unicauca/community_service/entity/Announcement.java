package co.edu.unicauca.community_service.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "announcements")
public class Announcement implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    private boolean newEntity = true;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(name = "author_user_id", nullable = false)
    private UUID authorUserId;

    @Column(name = "title", nullable = false, length = 100)
    private String title;

    @Column(name = "body", nullable = false, length = 2000)
    private String body;

    @Column(name = "published_at", nullable = false)
    private Instant publishedAt;

    @OneToOne(mappedBy = "announcement", fetch = FetchType.LAZY)
    private AnnouncementAttachment attachment;

    protected Announcement() {
    }

    public Announcement(UUID id, ResidentialComplex complex, UUID authorUserId, String title, String body,
            Instant publishedAt) {
        this.id = Objects.requireNonNull(id);
        this.complex = Objects.requireNonNull(complex);
        this.authorUserId = Objects.requireNonNull(authorUserId);
        this.title = Objects.requireNonNull(title);
        this.body = Objects.requireNonNull(body);
        this.publishedAt = Objects.requireNonNull(publishedAt);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.newEntity = false;
    }

    public void updateContent(String title, String body) {
        this.title = Objects.requireNonNull(title);
        this.body = Objects.requireNonNull(body);
    }

    public void clearAttachment() {
        this.attachment = null;
    }

    public ResidentialComplex getComplex() {
        return complex;
    }

    public UUID getAuthorUserId() {
        return authorUserId;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public AnnouncementAttachment getAttachment() {
        return attachment;
    }
}
