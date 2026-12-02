package cloud.mistry.combo;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;
import java.util.Map;


@Api(value="Words Combo App", description="Generates word and number combinations following a set pattern.")
@RestController
class ComboRestController
{
    private static final Combo myCombo = new Combo();

    @GetMapping("/combo")
    public String check()
    {
        if( myCombo==null )
        {
            return "Combo Analysis not initialised. Sorry.";
        }
        else
        {
            return "Combo Analysis ready to rock and roll - 2020!";
        }
    }

    @GetMapping("/combo/words")
    String GetWord()
    {
        return "At /combo/words";
    }


    @ApiOperation(value = "Takes in a 6 letter word and returns the numerical pattern for it.", response = Integer.class, responseContainer = "List")
    @GetMapping("/combo/words/{word}")
    List<Integer> GetWord(@PathVariable String word)
    {
        return myCombo.lookupWord(word);
    }

    @GetMapping("/combo/numbers")
    String GetNumber()
    {
        return "At /combo/numbers";
    }

    @ApiOperation(value = "Converts a 6 digit number into potential real words that could be generated from them.", response = String.class, responseContainer = "List")
    @GetMapping("/combo/numbers/{number}")
    List<String> GetNumber(@PathVariable String number)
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
                .body(Collections.singletonMap("error", ex.getMessage()));
    }
}