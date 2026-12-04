package am.mghon._43.catalog;

import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.util.List;

@Service
public class LevelBEstimateCalculator {
    public Result calculate(Long baseAmd, List<Long> selectedDeltasAmd) {
        if (baseAmd == null) {
            return new RequestQuote(selectedDeltasAmd);
        }

        BigInteger total = BigInteger.valueOf(baseAmd);
        for (long deltaAmd : selectedDeltasAmd) {
            total = total.add(BigInteger.valueOf(deltaAmd));
        }
        return new Price(total.max(BigInteger.ZERO).longValueExact(), selectedDeltasAmd);
    }

    public sealed interface Result permits Price, RequestQuote {
        List<Long> selectedDeltasAmd();
    }

    public record Price(long amd, List<Long> selectedDeltasAmd) implements Result {
        public Price {
            selectedDeltasAmd = List.copyOf(selectedDeltasAmd);
        }

        public long perPersonAmd(int partySize) {
            if (partySize <= 0) {
                throw new IllegalArgumentException("Party size must be positive");
            }
            long remainder = amd % partySize;
            return amd / partySize + (2 * remainder >= partySize ? 1 : 0);
        }
    }

    public record RequestQuote(List<Long> selectedDeltasAmd) implements Result {
        public RequestQuote {
            selectedDeltasAmd = List.copyOf(selectedDeltasAmd);
        }
    }
}
