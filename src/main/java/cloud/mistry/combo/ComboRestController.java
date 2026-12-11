package cloud.mistry.combo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


@Tag(name = "Words Combo App", description = "Generates word and number combinations following a set pattern.")
@RestController
class ComboRestController
{
    private final Combo myCombo;
    /**
     * Identifies GET /combo/numbers's content, which is fixed once the dictionary has loaded. Weak, because the
     * bytes differ with and without gzip.
     */
    private final String allNumbersETag;

    ComboRestController(Combo combo)
    {
        this.myCombo = combo;
        this.allNumbersETag = "W/\"" + Integer.toHexString(combo.allNumbers().hashCode()) + "\"";
    }

    /**
     * Health check: 503 when the dictionary didn't load, because number lookups can't find any words then.
     */
    @GetMapping("/combo")
    public ResponseEntity<String> check()
    {
        if( !myCombo.hasDictionary() )
        {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("Combo Analysis not initialised. Sorry.");
        }
        return ResponseEntity.ok("Combo Analysis ready.");
    }

    @Operation(summary = "Takes in a 6 letter word and returns the numerical pattern for it.")
    @GetMapping("/combo/words/{word}")
    List<Integer> lookupWord(@PathVariable("word") String word)
    {
        return myCombo.lookupWord(word);
    }

    @Operation(summary = "Converts a 6 digit number into the real words that could have produced it, most common first.")
    @GetMapping("/combo/numbers/{number}")
    List<String> lookupNumber(@PathVariable("number") String number)
    {
        return myCombo.lookupNumber(number);
    }

    /**
     * The whole dictionary in one response, for the city page: 13,947 numbers, about 651 KB of JSON (139 KB
     * gzipped). Without a dictionary it's {} rather than an error, like a number lookup returning [].
     * A browser keeps its copy and checks it with the ETag; an unchanged list is a 304 that's never serialised.
     */
    @Operation(summary = "Lists every number that has words, each with its words most common first and their English Wikipedia counts.")
    @GetMapping("/combo/numbers")
    ResponseEntity<Map<String, List<RankedWord>>> allNumbers()
    {
        return ResponseEntity.ok().eTag(allNumbersETag).cacheControl(CacheControl.noCache()).body(myCombo.allNumbers());
    }

    /**
     * Invalid input gets a 400 problem detail (RFC 9457). The Content-Type is pinned to application/problem+json
     * so it never depends on the Accept header: a browser never gets HTML, and an Accept header Spring can't
     * parse still gets a body. The detail is Combo's fixed validation message, which never includes the input.
     */
    // @ResponseStatus makes springdoc list this 400 on every endpoint; @ApiResponse gives it the real media type.
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ApiResponse(responseCode = "400", description = "Invalid word or number",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException ex)
    {
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage()));
    }
}