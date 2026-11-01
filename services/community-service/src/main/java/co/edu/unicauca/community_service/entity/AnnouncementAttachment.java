package co.edu.unicauca.community_service.entity;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "announcement_attachments")
public class AnnouncementAttachment {

    @Id
    @Column(name = "announcement_id")
    private UUID announcementId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "announcement_id")
    private Announcement announcement;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "content")
    private byte[] content;

    @Column(name = "asset_id", unique = true)
    private String assetId;

    @Column(name = "public_id", unique = true)
    private String publicId;

    @Column(name = "resource_type", length = 16)
    private String resourceType;

    @Column(name = "delivery_type", length = 32)
    private String deliveryType;

    @Column(name = "format", length = 16)
    private String format;

    @Column(name = "bytes")
    private Long bytes;

    @Column(name = "width")
    private Integer width;

    @Column(name = "height")
    private Integer height;

    protected AnnouncementAttachment() {
    }

    public AnnouncementAttachment(Announcement announcement, String fileName, String contentType, byte[] content) {
        this.announcement = Objects.requireNonNull(announcement);
        this.fileName = Objects.requireNonNull(fileName);
        this.contentType = Objects.requireNonNull(contentType);
        this.content = Objects.requireNonNull(content).clone();
        this.sizeBytes = this.content.length;
    }

    public AnnouncementAttachment(Announcement announcement, String fileName, String contentType,
            String assetId, String publicId, String resourceType, String deliveryType, String format,
            long bytes, int width, int height) {
        this.announcement = Objects.requireNonNull(announcement);
        this.fileName = Objects.requireNonNull(fileName);
        this.contentType = Objects.requireNonNull(contentType);
        this.assetId = Objects.requireNonNull(assetId);
        this.publicId = Objects.requireNonNull(publicId);
        this.resourceType = Objects.requireNonNull(resourceType);
        this.deliveryType = Objects.requireNonNull(deliveryType);
        this.format = Objects.requireNonNull(format);
        this.bytes = bytes;
        this.width = width;
        this.height = height;
        this.sizeBytes = bytes;
    }

    public UUID getAnnouncementId() {
        return announcementId;
    }

    public Announcement getAnnouncement() {
        return announcement;
    }

    public String getFileName() {
        return fileName;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public byte[] getContent() {
        return content == null ? null : content.clone();
    }

    public String getAssetId() {
        return assetId;
    }

    public String getPublicId() {
        return publicId;
    }

    public String getResourceType() {
        return resourceType;
    }

    public String getDeliveryType() {
        return deliveryType;
    }

    public String getFormat() {
        return format;
    }

    public Long getBytes() {
        return bytes;
    }

    public Integer getWidth() {
        return width;
    }

    public Integer getHeight() {
        return height;
    }

    public boolean isImage() {
        return publicId != null;
    }
}
