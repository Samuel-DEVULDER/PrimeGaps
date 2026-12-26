package primegap.sieve;

import java.util.stream.IntStream;

import primegap.util.math.UInt;

/**
 * This implementation is based on the classic Sieve of Eratosthenes algorithm,
 * but it is optimized for finding large primes starting from an arbitrary
 * UInt position. The sieve uses a sliding window approach, where a
 * fixed-size bit array represents a range of numbers, and the algorithm marks
 * multiples of discovered primes as composite within that window. As the window
 * slides forward, new primes are discovered and used to mark their multiples in
 * subsequent windows.
 */
public class SlidingWindowSieve extends AbstractSlidingWindowSieve {
	/**
	 * Constructs a new windowed sieve.
	 * 
	 * @param size   the size of the bit array (in longs). Window covers size*128
	 *               consecutive numbers (size*64 odd numbers). For optimal
	 *               alignment, size should be chosen such that size*128 is a
	 *               convenient range (e.g., powers of 2).
	 * @param primes the shared TreeSet to store discovered primes
	 */
	public SlidingWindowSieve(SieveGap sieve, int size, boolean doubleBuffer) {
		super(sieve, adaptSize(size), adaptRange(adaptSize(size) * 64), doubleBuffer);
		bootstrap();
	}

	/**
	 * Adjusts the requested tabLen for safety and wheel alignment. Default
	 * (wheel2): clamp so that windowRange = tabLen*128 fits in a long.
	 */
	static protected int adaptSize(int size) {
		return Math.min(size, Integer.MAX_VALUE / 64); // windowSize=size*64 must fit int
	}

	/**
	 * Computes the real numeric range from the number of candidate bits. Default
	 * (wheel2): 1 bit = 2 integers.
	 */
	static protected long adaptRange(int totalBits) {
		return totalBits * 2L;
	}

	/**
	 * Converts bit index k to numeric offset from start. Default (wheel2): bit k ->
	 * 2k.
	 */
	protected long bitposToNum(int bitpos) {
		long l = bitpos & 0xFFFFFFFFL;
		return l << 1;
	}

	/**
	 * Seeds the sieve: sets window start and initialises the pending iterator.
	 * Default (wheel2): start at 3, bootstrap via IntStream.of(0).
	 */
	protected void bootstrap() {
		setStart(THREE);
		pending = IntStream.of(-3).iterator();
	}

	/**
	 * Clears the bit for each odd multiple of p within the current window. Uses bit
	 * S * accumulation to minimize memory accesses (one write per long).
	 * <p>
	 * Since only odd numbers are represented, bit k corresponds to number start +
	 * 2*k. For an odd prime p, consecutive odd multiples are spaced by 2*p in
	 * number space, which corresponds to spacing p in bit position space.
	 * </p>
	 * 
	 * @param p an odd prime number
	 */
	protected void markMultiplesOf(UInt start, long tab[], UInt p) {
		if (windowEndIsLong) {
			markMultiplesOfLong(start.longValue(), tab, p.longValue());
		} else {
			markMultiplesOfBigInt(start, tab, p);
		}
	}

	protected void markMultiplesOfBigInt(UInt start, long tab[], UInt p) {
		long pl = p.longValue();
		long n;
		if (p.bitLength() <= 64) {
			// Find offset to first multiple of p >= start
			long r = start.mod(pl);
			n = r == 0L ? 0L : pl - r;
			// Skip even multiples: add p when the offset points to an even one
			if ((n & 1L) != 0L) {
				long adjusted = n + pl;
				if (Long.compareUnsigned(adjusted, n) < 0)
					return; // overflow far beyond the window range
				n = adjusted;
			}
			// Skip if beyond range
			if (Long.compareUnsigned(n, windowRange) >= 0)
				return;
		} else {
			UInt nBig = start.remainder(p);
			if (nBig.signum() > 0)
				nBig = p.subtract(nBig);
			if (nBig.testBit(0))
				nBig = nBig.add(p);
			if (nBig.compareTo(windowRange_bigint) >= 0)
				return;
			n = nBig.longValue();
		}

		// Convert to bit position
		int bitPos = (int) (n >>> 1);

		// Check if p is small enough to have multiple occurrences
		// that is p < windowRange/2 = windowSize
		if (p.compareTo(windowSize_bigint) >= 0) {
			updateTab(tab, bitPos >>> 6, 1L << (bitPos & 63));
		} else {
			updateSeq(tab, bitPos, windowSize, p.longValue());
		}
	}

	protected void markMultiplesOfLong(long start, long tab[], long p) {
		long n = start % p;
		if (n != 0)
			n = p - n;
		if ((n & 1) != 0)
			n += p;

		if (n >= windowRange)
			return;

		int bitPos = ((int) n >>> 1);

		if (p >= windowSize) {
			updateTab(tab, bitPos >>> 6, 1L << (bitPos & 63));
		} else {
			updateSeq(tab, bitPos, windowSize, p);
		}
	}

	protected void updateSeq(long[] tab, int from, long to, long step) {
		if (step >= 64) {
			updateSeqBigSteps(tab, from, to, step);
		} else {
			// Accumulate bits to clear
			int i = from >>> 6;
			long mask = 1L << (63 & from);

			// Small prime: multiple odd multiples in window
			for (long pos = from; (pos += step) < to;) {// Use long here to avoid overflow in loop
				int nextI = (int) (pos >>> 6);

				// Flush mask when moving to different long
				if (nextI != i) {
					updateTab(tab, i, mask);
					i = nextI;
					mask = 0;
				}

				mask |= (1L << (63 & (int) pos));
			}

			// Apply final mask
			updateTab(tab, i, mask);
		}
	}

	@SuppressWarnings("unused")
	protected void updateSeqBigSteps(long[] tab, int from, long to, long step) {
		if (windowRange >= 0x2000000 && to + step >= Integer.MAX_VALUE) { // Avoid overflow in loop
			for (long pos = from; pos < to; pos += step) {
				updateTab(tab, (int) (pos >>> 6), 1L << (63 & pos));
			}
		} else {
			int i_to = (int) to, i_step = (int) step, pos = from;
			do {
				updateTab(tab, pos >>> 6, 1L << (pos & 63));
			} while ((pos += i_step) < i_to);
		}
	}
}