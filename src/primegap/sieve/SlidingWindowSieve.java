package primegap.sieve;

import java.util.Arrays;
import java.util.stream.IntStream;

import primegap.util.IncreasingUInts;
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
	 * Primes at or above this value keep their bit offset from one window to the
	 * next instead of recomputing {@code start % p} for every window.
	 */
	private static final long PERSISTENT_MIN_PRIME = 8192L;

	/** Guards the persistent offset tables shared by prefetch and main marking. */
	private final Object offsetLock = new Object();
	/** Prime p for entry j (limit is restricted to 31 bits on this path). */
	protected int[] offsetPrimes = new int[0];
	/** windowSize % p for p < windowSize, used to slide offsets without division. */
	protected int[] offsetSteps = new int[0];
	/** Bit offset of the first odd multiple of p in the current window. */
	protected int[] offsetValues = new int[0];
	/** Index in the offset tables of the first prime < PERSISTENT_MIN_PRIME. */
	private int offsetBaseIndex = -1;
	/** First offset table index with p >= windowSize, or -1 when none yet. */
	protected int offsetLargeIndex = -1;
	private int offsetCount = 0;
	private long offsetLastStart = 0L;
	private boolean offsetLastValid = false;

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

	private static int firstBitOffset(long start, int p) {
		long n = start % p;
		if (n != 0L)
			n = p - n;
		if ((n & 1L) != 0L)
			n += p;
		return (int) (n >>> 1);
	}

	/**
	 * Marks all multiples using persistent per-prime bit offsets once the prime
	 * collection is complete. The classic path computes {@code start % p} for every
	 * prime and every window; keeping offsets removes that division from medium
	 * and large primes, which dominate the cost at large search starts.
	 */
	@Override
	protected void doMarkAllMultiples(UInt start, long[] tab, IncreasingUInts primes, UInt limit) {
		if (tryMarkPersistent(start, tab, primes, limit))
			return;
		super.doMarkAllMultiples(start, tab, primes, limit);
	}

	/**
	 * Tries to fill {@code tab} using persistent per-prime offsets.
	 *
	 * @return {@code true} when the window was fully marked, {@code false} when
	 *         the classic path must be used
	 */
	protected final boolean tryMarkPersistent(UInt start, long[] tab, IncreasingUInts primes, UInt limit) {
		// Persistent offsets pay off once primes >= windowSize (single mark per
		// window) dominate; when limit <= windowSize every prime is re-marked many
		// times per window and the offset table only adds overhead.
		if (!primes.isFull() || !windowEndIsLong || limit.bitLength() > 31
				|| limit.compareTo(windowSize_bigint) <= 0)
			return false;
		long startLow = start.longValue();
		if (startLow < 0L)
			return false;
		var col = primes.upTo(limit);
		int count = col.size();
		UInt[] array = col.toArray(IncreasingUInts.EMPTY);
		if (count <= 0 || array == null || array.length < count)
			return false;

		synchronized (offsetLock) {
			fillTab(tab, 0);
			if (offsetBaseIndex < 0) {
				int i = 0;
				while (i < count && array[i].longValue() < PERSISTENT_MIN_PRIME)
					i++;
				if (i == count) {
					markSmallPrimes(startLow, tab, array, count);
					return true;
				}
				offsetBaseIndex = i;
			}

			int lowEnd = Math.min(count, offsetBaseIndex);
			markSmallPrimes(startLow, tab, array, lowEnd);

			int highCount = Math.max(0, count - offsetBaseIndex);
			if (highCount == 0) {
				offsetLastValid = false;
				return true;
			}
			if (offsetPrimes.length < highCount) {
				int cap = Math.max(highCount, Math.max(4096, offsetPrimes.length * 2));
				offsetPrimes = Arrays.copyOf(offsetPrimes, cap);
				offsetSteps = Arrays.copyOf(offsetSteps, cap);
				offsetValues = Arrays.copyOf(offsetValues, cap);
			}

			if (offsetCount == highCount && offsetLastValid && startLow - offsetLastStart == windowRange) {
				markOffsetsForward(tab, highCount);
				offsetLastStart = startLow;
				return true;
			}

			if (offsetCount > 0) {
				long delta = startLow - offsetLastStart;
				if (!offsetLastValid) {
					recomputeOffsets(startLow, offsetCount);
				} else if (delta == 0L) {
					// Same window: offsets are already current.
				} else if (delta % windowRange == 0L) {
					shiftOffsets(startLow, delta / windowRange, offsetCount);
				} else {
					recomputeOffsets(startLow, offsetCount);
				}
			}
			int oldCount = offsetCount;
			for (int j = oldCount; j < highCount; j++) {
				int p = (int) array[offsetBaseIndex + j].longValue();
				offsetPrimes[j] = p;
				if (p < windowSize) {
					offsetSteps[j] = windowSize % p;
				} else if (offsetLargeIndex < 0) {
					offsetLargeIndex = j;
				}
				offsetValues[j] = firstBitOffset(startLow, p);
			}
			if (highCount > offsetCount)
				offsetCount = highCount;
			offsetLastStart = startLow;
			offsetLastValid = true;
			markOffsetsCurrent(tab, Math.min(highCount, offsetCount));
			return true;
		}
	}

	protected void markSmallPrimes(long startLow, long[] tab, UInt[] array, int count) {
		for (int k = 0; k < count; k++)
			markMultiplesOfLong(startLow, tab, array[k].longValue());
	}

	private void recomputeOffsets(long startLow, int n) {
		for (int j = 0; j < n; j++)
			offsetValues[j] = firstBitOffset(startLow, offsetPrimes[j]);
	}

	private void shiftOffsets(long startLow, long deltaK, int n) {
		if (deltaK == 1L) {
			for (int j = 0; j < n; j++) {
				int p = offsetPrimes[j];
				int step = p < windowSize ? offsetSteps[j] : windowSize;
				int a = offsetValues[j] - step;
				if (a < 0)
					a += p;
				offsetValues[j] = a;
			}
		} else if (deltaK == -1L) {
			for (int j = 0; j < n; j++) {
				int p = offsetPrimes[j];
				int step = p < windowSize ? offsetSteps[j] : windowSize;
				long a = (long) offsetValues[j] + step;
				if (a >= p)
					a -= p;
				offsetValues[j] = (int) a;
			}
		} else if (deltaK > -8L && deltaK < 8L) {
			int k = (int) Math.abs(deltaK);
			int sign = deltaK > 0L ? -1 : 1;
			for (int j = 0; j < n; j++) {
				long p = offsetPrimes[j];
				long step = p < windowSize ? offsetSteps[j] : windowSize;
				long a = offsetValues[j];
				for (int t = 0; t < k; t++) {
					a += sign * step;
					if (a < 0L)
						a += p;
					else if (a >= p)
						a -= p;
				}
				offsetValues[j] = (int) a;
			}
		} else {
			recomputeOffsets(startLow, n);
		}
	}

	protected void markOffsetsForward(long[] tab, int markCount) {
		int largeIdx = offsetLargeIndex < 0 ? markCount : Math.min(offsetLargeIndex, markCount);
		for (int j = 0; j < largeIdx; j++) {
			int p = offsetPrimes[j];
			int a = offsetValues[j] - offsetSteps[j];
			if (a < 0)
				a += p;
			offsetValues[j] = a;
			updateSeq(tab, a, windowSize, p);
		}
		for (int j = largeIdx; j < markCount; j++) {
			int p = offsetPrimes[j];
			int a = offsetValues[j] - windowSize;
			if (a < 0)
				a += p;
			offsetValues[j] = a;
			if (a < windowSize)
				updateTab(tab, a >>> 6, 1L << (a & 63));
		}
	}

	protected void markOffsetsCurrent(long[] tab, int markCount) {
		int largeIdx = offsetLargeIndex < 0 ? markCount : Math.min(offsetLargeIndex, markCount);
		for (int j = 0; j < largeIdx; j++)
			updateSeq(tab, offsetValues[j], windowSize, offsetPrimes[j]);
		for (int j = largeIdx; j < markCount; j++) {
			int a = offsetValues[j];
			if (a < windowSize)
				updateTab(tab, a >>> 6, 1L << (a & 63));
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