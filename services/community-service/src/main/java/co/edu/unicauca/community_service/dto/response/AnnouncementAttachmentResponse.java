package co.edu.unicauca.community_service.dto.response;

public record AnnouncementAttachmentResponse(String fileName, String contentType, long sizeBytes,
        boolean hasImage) {

    public AnnouncementAttachmentResponse(String fileName, String contentType, long sizeBytes) {
        this(fileName, contentType, sizeBytes, contentType != null && contentType.startsWith("image/"));
    }
}
