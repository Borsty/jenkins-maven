package io.jenkins.plugins.mavenstep.sharing;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Provider;
import javax.inject.Singleton;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.spi.connector.transport.Transporter;
import org.eclipse.aether.spi.connector.transport.TransporterFactory;
import org.eclipse.aether.transfer.NoTransporterException;

/** Comes before all other ways to reach a repository and wraps the one that Maven would have used. */
@Named("jenkins-share")
@Singleton
public class ShareTransporterFactory implements TransporterFactory {
    private final Provider<Map<String, TransporterFactory>> factories;

    @Inject
    public ShareTransporterFactory(Provider<Map<String, TransporterFactory>> factories) {
        this.factories = factories; // a provider, because this factory is one of them
    }

    @Override
    public float getPriority() {
        return Float.POSITIVE_INFINITY; // Maven itself uses the highest finite number
    }

    @Override
    public Transporter newInstance(RepositorySystemSession session, RemoteRepository repository)
            throws NoTransporterException {
        Object directory = session.getConfigProperties().get(Sharing.PROPERTY);
        if (directory == null || !repository.getProtocol().matches("(?i)https?")) {
            throw new NoTransporterException(repository, "Nothing to share"); // Maven asks the next factory
        }
        return new ShareTransporter(
                next(session, repository),
                Sharing.in(directory, session.getConfigProperties().get(Sharing.TRUST_PROPERTY)));
    }

    private Transporter next(RepositorySystemSession session, RemoteRepository repository)
            throws NoTransporterException {
        List<TransporterFactory> others = factories.get().values().stream()
                .filter(factory -> !(factory instanceof ShareTransporterFactory))
                .sorted(Comparator.comparing((TransporterFactory factory) -> priority(session, factory))
                        .reversed())
                .collect(Collectors.toList());
        for (TransporterFactory factory : others) {
            try {
                return factory.newInstance(session, repository);
            } catch (NoTransporterException e) {
                // the next one may support it
            }
        }
        throw new NoTransporterException(repository);
    }

    /** As in Maven, which lets the configuration change the order. */
    private static float priority(RepositorySystemSession session, TransporterFactory factory) {
        Class<?> type = factory.getClass();
        for (String name : new String[] {type.getName(), type.getSimpleName()}) {
            Object configured = session.getConfigProperties().get("aether.priority." + name);
            if (configured != null) {
                try {
                    return Float.parseFloat(configured.toString());
                } catch (NumberFormatException e) {
                    // not a priority
                }
            }
        }
        return factory.getPriority();
    }
}
