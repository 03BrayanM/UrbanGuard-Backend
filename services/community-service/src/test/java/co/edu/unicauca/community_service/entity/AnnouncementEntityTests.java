package co.edu.unicauca.community_service.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import co.edu.unicauca.community_service.dto.response.AnnouncementAttachmentResponse;

class AnnouncementEntityTests {

    private static final UUID AUTHOR = UUID.randomUUID();

    private static ResidentialComplex complex() {
        return new ResidentialComplex("Conjunto Test", "Calle 1 # 2-3", "Popayán", 10);
    }

    @Test
    void announcementExposesItsDataAndTracksPersistenceState() {
        UUID id = UUID.randomUUID();
        Instant publishedAt = Instant.parse("2026-10-31T12:00:00Z");
        ResidentialComplex complex = complex();
        Announcement announcement = new Announcement(id, complex, AUTHOR, "Aviso", "Cuerpo", publishedAt);

        assertThat(announcement.getId()).isEqualTo(id);
        assertThat(announcement.getComplex()).isSameAs(complex);
        assertThat(announcement.getAuthorUserId()).isEqualTo(AUTHOR);
        assertThat(announcement.getTitle()).isEqualTo("Aviso");
        assertThat(announcement.getBody()).isEqualTo("Cuerpo");
        assertThat(announcement.getPublishedAt()).isEqualTo(publishedAt);
        assertThat(announcement.getAttachment()).isNull();
        assertThat(announcement.isNew()).isTrue();

        announcement.markNotNew();

        assertThat(announcement.isNew()).isFalse();
    }

    @Test
    void announcementRejectsMissingMandatoryFields() {
        Instant publishedAt = Instant.now();
        ResidentialComplex complex = complex();
        assertThatThrownBy(() -> new Announcement(null, complex, AUTHOR, "t", "b", publishedAt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), null, AUTHOR, "t", "b", publishedAt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), complex, null, "t", "b", publishedAt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), complex, AUTHOR, null, "b", publishedAt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), complex, AUTHOR, "t", null, publishedAt))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Announcement(UUID.randomUUID(), complex, AUTHOR, "t", "b", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void embeddedAttachmentExposesContentAndIsNotAnImage() {
        Announcement announcement = new Announcement(UUID.randomUUID(), complex(), AUTHOR, "Aviso", "Cuerpo",
                Instant.now());
        byte[] content = {1, 2, 3};
        AnnouncementAttachment attachment = new AnnouncementAttachment(announcement, "doc.pdf",
                "application/pdf", content);

        assertThat(attachment.getAnnouncement()).isSameAs(announcement);
        assertThat(attachment.getAnnouncementId()).isNull();
        assertThat(attachment.getFileName()).isEqualTo("doc.pdf");
        assertThat(attachment.getContentType()).isEqualTo("application/pdf");
        assertThat(attachment.getSizeBytes()).isEqualTo(3);
        assertThat(attachment.isImage()).isFalse();
        assertThat(attachment.getAssetId()).isNull();
        assertThat(attachment.getContent()).containsExactly(1, 2, 3);

        content[0] = 99;
        byte[] exposed = attachment.getContent();
        exposed[1] = 99;
        assertThat(attachment.getContent()).containsExactly(1, 2, 3);
    }

    @Test
    void storedAttachmentExposesCloudinaryMetadataAndIsAnImage() {
        Announcement announcement = new Announcement(UUID.randomUUID(), complex(), AUTHOR, "Aviso", "Cuerpo",
                Instant.now());
        AnnouncementAttachment attachment = new AnnouncementAttachment(announcement, "foto.png", "image/png",
                "asset-1", "announcements/x", "image", "authenticated", "png", 42L, 2, 3);

        assertThat(attachment.getAssetId()).isEqualTo("asset-1");
        assertThat(attachment.getPublicId()).isEqualTo("announcements/x");
        assertThat(attachment.getResourceType()).isEqualTo("image");
        assertThat(attachment.getDeliveryType()).isEqualTo("authenticated");
        assertThat(attachment.getFormat()).isEqualTo("png");
        assertThat(attachment.getBytes()).isEqualTo(42L);
        assertThat(attachment.getWidth()).isEqualTo(2);
        assertThat(attachment.getHeight()).isEqualTo(3);
        assertThat(attachment.getSizeBytes()).isEqualTo(42L);
        assertThat(attachment.isImage()).isTrue();
        assertThat(attachment.getContent()).isNull();
    }

    @Test
    void attachmentResponseDerivesImageFlagFromContentType() {
        assertThat(new AnnouncementAttachmentResponse("a.png", "image/png", 1L).hasImage()).isTrue();
        assertThat(new AnnouncementAttachmentResponse("a.pdf", "application/pdf", 1L).hasImage()).isFalse();
        assertThat(new AnnouncementAttachmentResponse("a", null, 1L).hasImage()).isFalse();
    }
}
