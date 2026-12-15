package cloud.mistry.combo;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;

/**
 * GET /combo/numbers's response, made once. The dictionary never changes after loading, so its 651 KB of JSON
 * is written and gzipped (to about 139 KB) when the app starts. Done per request, as Spring and Tomcat would,
 * that cost about 45 ms of CPU each time: a few clients without a cached copy could keep the server too busy
 * to answer its probes. Tomcat leaves a response that already has a Content-Encoding alone.
 */
final class AllNumbersResponse
{
    private final byte[] json;
    private final byte[] gzipped;

    /**
     * SHA-256 of the JSON (the first 128 bits, in hex), so anything that changes the JSON changes the ETag: a
     * new dictionary, a new field or a Jackson upgrade. Not Map.hashCode(): string hash codes collide easily, and
     * two dictionaries sharing a validator would leave a browser on the old city. Weak, because one ETag covers
     * the gzipped and the plain copy.
     */
    private final String eTag;

    /** @param numbers What the endpoint returns, written with the same JsonMapper Spring would use. */
    AllNumbersResponse(Object numbers, JsonMapper json)
    {
        this.json = json.writeValueAsBytes(numbers);
        this.gzipped = gzip(this.json);
        this.eTag = "W/\"" + digestOf(this.json) + "\"";
    }

    /** The gzipped copy for clients that accept gzip, else the plain one; either way a 304 when unchanged. */
    ResponseEntity<byte[]> to(String acceptEncoding)
    {
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok()
                .eTag(eTag)
                .cacheControl(CacheControl.noCache())
                .varyBy(HttpHeaders.ACCEPT_ENCODING)
                .contentType(MediaType.APPLICATION_JSON);
        return acceptsGzip(acceptEncoding) ? ok.header(HttpHeaders.CONTENT_ENCODING, "gzip").body(gzipped) : ok.body(json);
    }

    /**
     * Whether an Accept-Encoding header (RFC 9110, section 12.5.3) accepts gzip: named with a q above 0, or
     * covered by * when gzip isn't named. No header, or a q that isn't a number, gets the plain JSON, which
     * every client can read.
     */
    static boolean acceptsGzip(String acceptEncoding)
    {
        if( acceptEncoding == null ) return false;
        Double gzip = null;
        Double any = null;
        for( String coding : acceptEncoding.split(",") )
        {
            String[] parts = coding.split(";");
            String name = parts[0].trim().toLowerCase(Locale.ROOT);
            double q = 1;
            for( int i = 1; i < parts.length; i++ )
            {
                String param = parts[i].trim().toLowerCase(Locale.ROOT);
                if( param.startsWith("q=") ) q = qualityOf(param.substring(2));
            }
            if( name.equals("gzip") || name.equals("x-gzip") ) gzip = q;
            else if( name.equals("*") ) any = q;
        }
        Double chosen = gzip != null ? gzip : any;
        return chosen != null && chosen > 0;
    }

    private static double qualityOf(String q)
    {
        try
        {
            return Double.parseDouble(q.trim());
        }
        catch( NumberFormatException e )
        {
            return 0;
        }
    }

    private static byte[] gzip(byte[] bytes)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try( GZIPOutputStream gzip = new GZIPOutputStream(out) )
        {
            gzip.write(bytes);
        }
        catch( IOException e )
        {
            throw new UncheckedIOException("Can't happen: gzipping into memory", e);
        }
        return out.toByteArray();
    }

    private static String digestOf(byte[] bytes)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes), 0, 16);
        }
        catch( NoSuchAlgorithmException e )
        {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
