package primegap;

import java.math.BigInteger;
import java.util.stream.IntStream;

import primegap.util.math.UInt;

/**
 * This implementation finds the next prime after n! + 2, where n is the gap
 * size. This is based on the fact that for any integer n > 1, n! + 2 is not
 * divisible by any integer from 2 to n, and thus has a good chance of being
 * prime or having a large prime factor.
 */
public class FactorialGap extends AbstractPrimeGap {

	BigInteger factorial(int n) {
		return IntStream.range(2, n + 1).mapToObj(BigInteger::valueOf).reduce(BigInteger.ONE, BigInteger::multiply);
	}

	@Override
	protected UInt find(int gap, UInt P) {
		return prevPrime(UInt.of(factorial(gap)).add(2L));
	}

	public static void main(String[] args) {
		new FactorialGap().run();
	}

}
