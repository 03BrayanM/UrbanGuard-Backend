package co.edu.unicauca.community_service.dto.response;

import java.util.List;

public record VisitorHistoryPageResponse(List<VisitorHistoryItemResponse> content,
        int page, int size, long totalElements, int totalPages) {
}
