package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.client.IdentityClient;
import co.edu.unicauca.security_service.client.MediaStorage;
import co.edu.unicauca.security_service.dto.request.CreatePatrolReportRequest;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.PatrolReportRepository;
import co.edu.unicauca.security_service.validation.PatrolImageValidator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PatrolReportCategoryTest {
    @Test
    void rejectsUnsupportedCategoryBeforeValidatingImage() {
        PatrolImageValidator images = mock(PatrolImageValidator.class);
        PatrolReportService service = service(images);

        assertThatThrownBy(() -> service.create(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                new CreatePatrolReportRequest("Description", "UNSUPPORTED", null, null),
                mock(MultipartFile.class), "key"))
                .isInstanceOf(PatrolApiException.class);

        verifyNoInteractions(images);
    }

    @Test
    void acceptsSupportedAndUnspecifiedCategories() {
        PatrolImageValidator images = mock(PatrolImageValidator.class);
        MultipartFile image = mock(MultipartFile.class);
        IllegalStateException validationStop = new IllegalStateException("stop after category validation");
        doThrow(validationStop).when(images).validate(image);
        PatrolReportService service = service(images);

        List<String> categories = List.of("SECURITY", "INFRASTRUCTURE", "LIGHTING", "CLEANING", "OTHER");
        for (String category : categories) {
            assertThatThrownBy(() -> service.create(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                    new CreatePatrolReportRequest("Description", category, null, null), image, "key"))
                    .isSameAs(validationStop);
        }
        assertThatThrownBy(() -> service.create(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                new CreatePatrolReportRequest("Description", null, null, null), image, "key"))
                .isSameAs(validationStop);

        verify(images, org.mockito.Mockito.times(categories.size() + 1)).validate(image);
    }

    private static PatrolReportService service(PatrolImageValidator images) {
        return new PatrolReportService(mock(PatrolReportRepository.class), images, mock(MediaStorage.class),
                mock(PlatformTransactionManager.class), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                mock(ObjectMapper.class), mock(IdentityClient.class));
    }
}
