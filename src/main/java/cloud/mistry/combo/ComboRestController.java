package cloud.mistry.combo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


@Tag(name = "Words Combo App", description = "Generates word and number combinations following a set pattern.")
@RestController
class ComboRestController
{
    private final Combo myCombo;

    ComboRestController(Combo combo)
    {
        this.myCombo = combo;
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
        return ResponseEntity.ok("Combo Analysis ready to rock and roll - 2020!");
    }

    @GetMapping("/combo/words")
    String wordsIndex()
    {
        return "At /combo/words";
    }


    @Operation(summary = "Takes in a 6 letter word and returns the numerical pattern for it.")
    @GetMapping("/combo/words/{word}")
    List<Integer> lookupWord(@PathVariable("word") String word)
    {
        return myCombo.lookupWord(word);
    }

    @GetMapping("/combo/numbers")
    String numbersIndex()
    {
        return "At /combo/numbers";
    }

    @Operation(summary = "Converts a 6 digit number into the real words that could have produced it.")
    @GetMapping("/combo/numbers/{number}")
    List<String> lookupNumber(@PathVariable("number") String number)
    {
        return myCombo.lookupNumber(number);
    }

    /**
     * Invalid input gets a 400 with a JSON body. The Content-Type is fixed to JSON so a browser
     * never renders the response as HTML.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException ex)
    {
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", ex.getMessage()));
    }
}