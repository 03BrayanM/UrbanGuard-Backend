package co.edu.unicauca.notification_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import co.edu.unicauca.notification_service.client.CommunityClient;
import co.edu.unicauca.notification_service.client.IdentityClient;
import co.edu.unicauca.notification_service.dto.RegisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import co.edu.unicauca.notification_service.service.DeviceTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Carrera de upsert concurrente del mismo par (fcm_token, conjunto_id): debe
 * quedar una sola fila con los datos del ganador.
 */
@SpringBootTest
class DeviceTokenUpsertPostgresIT extends PostgresRabbitSupport {

	@MockitoBean
	co.edu.unicauca.notification_service.push.PushSender sender;
	@MockitoBean
	IdentityClient identity;
	@MockitoBean
	CommunityClient community;
	@Autowired
	DeviceTokenService service;
	@Autowired
	DeviceTokenRepository tokens;

	@Test
	void concurrentUpsertKeepsSingleRow() throws Exception {
		UUID conjunto = UUID.randomUUID();
		UUID firstUser = UUID.randomUUID();
		UUID secondUser = UUID.randomUUID();
		when(identity.currentUserId("jwt")).thenReturn(firstUser, secondUser);
		when(community.context("jwt")).thenReturn(new CommunityClient.CommunityContext(
				List.of(new CommunityClient.MembershipView(conjunto, "RESIDENT")), List.of()));
		CyclicBarrier barrier = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<?> one = pool.submit(() -> race(barrier,
					new RegisterDeviceTokenRequest("fcm-race", "dev-1", conjunto), "jwt"));
			Future<?> two = pool.submit(() -> race(barrier,
					new RegisterDeviceTokenRequest("fcm-race", "dev-2", conjunto), "jwt"));
			one.get();
			two.get();
		} finally {
			pool.shutdownNow();
		}

		List<DeviceToken> rows = tokens.findAll().stream()
				.filter(t -> "fcm-race".equals(t.getFcmToken()) && conjunto.equals(t.getConjuntoId()))
				.toList();
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).getUserId()).isIn(firstUser, secondUser);
		assertThat(rows.get(0).isActive()).isTrue();
	}

	private void race(CyclicBarrier barrier, RegisterDeviceTokenRequest request, String jwt) {
		try {
			barrier.await();
			service.register(request, jwt);
		} catch (org.springframework.dao.DataIntegrityViolationException raceLost) {
			// Perdedor de la carrera: el UNIQUE es el candado final; la app reintenta.
		} catch (Exception ex) {
			throw new RuntimeException(ex);
		}
	}
}
