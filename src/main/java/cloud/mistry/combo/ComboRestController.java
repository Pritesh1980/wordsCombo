package cloud.mistry.combo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;


@Tag(name = "Words Combo App", description = "Generates word and number combinations following a set pattern.")
@RestController
class ComboRestController
{
    private final Combo myCombo;

    /** GET /combo/numbers, written and gzipped once: the dictionary is fixed once it has loaded. */
    private final AllNumbersResponse allNumbers;

    /** @param json Spring's JsonMapper, so GET /combo/numbers is written as any other response would be. */
    ComboRestController(Combo combo, JsonMapper json)
    {
        this.myCombo = combo;
        this.allNumbers = new AllNumbersResponse(combo.allNumbers(), json);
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
     * It is written and gzipped once (AllNumbersResponse), and a browser keeps its copy and checks it with the
     * ETag, so an unchanged list is a 304.
     */
    @Operation(summary = "Lists every number that has words, each with its words most common first and their English Wikipedia counts.")
    @ApiResponse(responseCode = "200", description = "OK",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(type = "object", additionalPropertiesSchema = RankedWord[].class)))
    @GetMapping(value = "/combo/numbers", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> allNumbers(@Parameter(hidden = true) @RequestHeader(name = HttpHeaders.ACCEPT_ENCODING, required = false) String acceptEncoding)
    {
        return allNumbers.to(acceptEncoding);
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