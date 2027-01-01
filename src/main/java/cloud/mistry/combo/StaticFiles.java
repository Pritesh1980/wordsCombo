package cloud.mistry.combo;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * How browsers cache static files (the city page, three.js from its WebJar, Swagger UI): they ask every time, and get
 * a 304 until the file's content, and so its ETag, really changes. Not Last-Modified: the jar dates every file
 * 1980-02-01, so a date can't say a file changed, and a browser left to guess keeps a file that old for years.
 * <p>
 * application.properties sets the no-cache and no-date part for the files Boot serves, but it has no setting for ETags,
 * and neither it nor a ResourceHandlerRegistrationCustomizer reaches Swagger UI, which springdoc registers itself. So
 * this adjusts every resource handler there is, whoever registered it.
 */
@Configuration(proxyBeanMethods = false)
class StaticFiles
{
    /** Static, so it is registered before the handler mappings it adjusts are created. */
    @Bean
    static BeanPostProcessor staticFileCaching()
    {
        ContentETags eTags = new ContentETags();
        return new BeanPostProcessor()
        {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName)
            {
                if( bean instanceof SimpleUrlHandlerMapping mapping )
                {
                    for( Object handler : mapping.getUrlMap().values() )
                    {
                        if( handler instanceof ResourceHttpRequestHandler resources ) revalidateEveryTime(resources, eTags);
                    }
                }
                return bean;
            }
        };
    }

    private static void revalidateEveryTime(ResourceHttpRequestHandler resources, ContentETags eTags)
    {
        resources.setEtagGenerator(eTags);
        resources.setUseLastModified(false);
        // A handler with its own rule keeps it: springdoc doesn't let browsers store the page it fills in.
        if( resources.getCacheControl() == null ) resources.setCacheControl(CacheControl.noCache());
    }

    /**
     * A file's ETag: the first 16 bytes of the SHA-256 of its content, as hex. Weak, because Tomcat won't gzip
     * a response with a strong ETag, and one validator covers both the gzipped and the plain copy. Each file is
     * read once; the key includes its date and size, so a file edited while the app runs (mvn spring-boot:run)
     * gets a new ETag.
     */
    static final class ContentETags implements Function<Resource, String>
    {
        private final Map<String, String> byFile = new ConcurrentHashMap<>();

        @Override
        public String apply(Resource resource)
        {
            try
            {
                String key = resource.getURL() + " " + resource.lastModified() + " " + resource.contentLength();
                return byFile.computeIfAbsent(key, ignored -> "W/\"" + digestOf(resource) + "\"");
            }
            catch( IOException | UncheckedIOException e )
            {
                // No ETag: the file is always sent in full, never wrongly answered with a 304.
                return null;
            }
        }

        private static String digestOf(Resource resource)
        {
            try( DigestInputStream in = new DigestInputStream(resource.getInputStream(), MessageDigest.getInstance("SHA-256")) )
            {
                in.transferTo(OutputStream.nullOutputStream());
                return HexFormat.of().formatHex(in.getMessageDigest().digest(), 0, 16);
            }
            catch( IOException e )
            {
                throw new UncheckedIOException(e);
            }
            catch( NoSuchAlgorithmException e )
            {
                throw new IllegalStateException("Every JVM has SHA-256", e);
            }
        }
    }
}
