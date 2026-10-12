package co.edu.unicauca.notification_service.push;

import java.io.FileInputStream;
import java.io.InputStream;

import co.edu.unicauca.notification_service.config.FirebaseProperties;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Inicializa el Firebase Admin SDK. La service account entra por configuración
 * (ruta a fichero montado como secreto), nunca en el repo. Si falta o es
 * ilegible, el arranque falla en el perfil por defecto; el perfil
 * {@code prototype} excluye esta configuración y usa el sender que loguea.
 */
@Configuration
@Profile("!prototype")
@ConditionalOnProperty(prefix = "app.firebase", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FirebaseConfig {

	@Bean
	FirebaseMessaging firebaseMessaging(FirebaseProperties props) {
		String path = props.credentialsPath();
		if (path == null || path.isBlank()) {
			throw new IllegalStateException(
					"Falta app.firebase.credentials-path: la service account de Firebase es obligatoria");
		}
		try {
			if (FirebaseApp.getApps().isEmpty()) {
				FirebaseOptions.Builder builder = FirebaseOptions.builder()
						.setCredentials(GoogleCredentials.fromStream(credentials(path)));
				if (props.projectId() != null && !props.projectId().isBlank()) {
					builder.setProjectId(props.projectId());
				}
				FirebaseApp.initializeApp(builder.build());
			}
			return FirebaseMessaging.getInstance();
		} catch (IllegalStateException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new IllegalStateException("No se pudo inicializar Firebase con " + path, ex);
		}
	}

	private InputStream credentials(String path) throws Exception {
		return new FileInputStream(path);
	}
}
