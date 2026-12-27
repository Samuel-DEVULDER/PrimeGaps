package attic;
import java.util.Arrays;
import java.util.function.Supplier;

import primegap.naive.ParallelMillerRabinGap;
import primegap.util.IncreasingUInts;
import primegap.util.math.UInt;

public class SieveGap2 extends ParallelMillerRabinGap {

	/**
	 * Windowed Sieve of Eratosthenes optimized for finding large primes starting
	 * from an arbitrary BigInteger position.
	 * <p>
	 * This implementation uses a bit-packed sliding window where each bit
	 * represents an odd number only (even numbers are skipped). Bit k represents
	 * the number: start + 2*k. Each long (64 bits) covers a range of 128
	 * consecutive numbers (64 odd + 64 even skipped).
	 * </p>
	 * <p>
	 * The sieve works incrementally: as primes are discovered, they are immediately
	 * used to mark their multiples as composite in the current and future windows.
	 * </p>
	 */
	static class SlidingWindowSieve2 implements Supplier<UInt> {
		/** Collection of all discovered primes, maintained in sorted order */
		final IncreasingUInts primes;

		/** Bit-packed array representing odd prime candidates in the current window */
		final long[] tab;
		final int tabLen;

		/** Number of odd candidates represented (= tab.length * 64) */
		final int windowSize;
		final UInt windowSize_;

		/** Real range covered by the window (= tab.length * 128) */
		final int windowRange;
		final UInt windowRange_;

		static final UInt ZERO = i(0);
		static final UInt ONE = i(1);
		static final UInt TWO = i(2);
		static final UInt THREE = i(3);

		/**
		 * Convenience method to create UInt from int.
		 * 
		 * @param v the integer value
		 * @return UInt representation of v
		 */
		static UInt i(int v) {
			return UInt.of(v & 0xFFFFFFFFL);
		}

		/** First odd number in the current window */
		UInt start;
		
		/* sqrt(start+windowRange) */
		UInt limit;

		/** Bit position of the last returned prime candidate (for iteration) */
		int last;

		/**
		 * Constructs a new windowed sieve.
		 * 
		 * @param size   the size of the bit array (in longs). Window covers size*128
		 *               consecutive numbers (size*64 odd numbers). For optimal
		 *               alignment, size should be chosen such that size*128 is a
		 *               convenient range (e.g., powers of 2).
		 * @param primes the shared TreeSet to store discovered primes
		 */
		public SlidingWindowSieve2(int size) {
			size = Math.min(size, Integer.MAX_VALUE / 128); // safety

			this.primes = new IncreasingUInts(1 << 24); // 16Mb

			this.windowSize = size * 64; // Number of bits/odd numbers
			this.windowRange = size * 128; // Actual consecutive numbers covered
			this.windowSize_ = v(this.windowSize);
			this.windowRange_ = v(this.windowRange);
			this.tab = newTab(this.tabLen = size);
		}

		long[] newTab(int size) {
			return new long[size];
		}

		void fillTab(long val) {
			Arrays.fill(tab, val);
		}

		void updateTab(int i, long mask) {
			tab[i] &= ~mask;
//			String s = Long.toBinaryString(tab[i]);
		}

		long getTab(int i) {
			return tab[i];
		}

		public long numPrimes() {
			return primes.sizeLong();
		}

		public UInt getLastPrime() {
			UInt last = primes.getLast();
			return last == null ? ZERO : last;
		}

		/**
		 * Positions the sieve window starting at the given number and initializes the
		 * bit array by sieving with all known primes up to sqrt(window_end).
		 * 
		 * @param start the starting position (will be adjusted to next odd if even)
		 */
		public void setStart(UInt start) {
			// Ensure start is odd
			if (start.testBit(0)) {
				this.start = start;
			} else {
				this.start = start.add(ONE);
			}

			double avg_gap = Math.rint(10 * getLastPrime().doubleValue() / numPrimes()) / 10.0;

			String s = "start = " + this.start + " #primes=" + numPrimes() + " gap=~" + avg_gap;
			System.err.print(s + "\b".repeat(s.length()));

			fillTab(-1L);

			// Sieve limit: sqrt(start + windowRange)
			limit = this.start.add(windowRange_).sqrt();
			markAllMultiples();

			last = 0;
		}

		void markAllMultiples() {
			primes.stream().takeWhile(p -> p.compareTo(limit) <= 0).forEach(this::markMultiplesOf);
		}

		/**
		 * Clears the bit for each odd multiple of p within the current window. Uses bit
		 * accumulation to minimize memory accesses (one write per long).
		 * <p>
		 * Since only odd numbers are represented, bit k corresponds to number start +
		 * 2*k. For an odd prime p, consecutive odd multiples are spaced by 2*p in
		 * number space, which corresponds to spacing p in bit position space.
		 * </p>
		 * 
		 * @param p an odd prime number
		 */
		void markMultiplesOf(UInt p) {
			// Find offset to first multiple of p >= start
			UInt n = start.remainder(p);
			if (!n.equals(ZERO))
				n = p.subtract(n);
			// n = 0..p-1

			// If n is even, advance to next odd multiple: n += p
			// (since p is odd, p + even = odd)
			if (n.testBit(0))
				n = n.add(p);

			// Skip if beyond range
			if (n.compareTo(windowRange_) >= 0)
				return;

			// Convert to bit position
			int bitPos = (int) (n.longValueExact() >>> 1);
			int i = bitPos >>> 6; // Index in tab array
			int b = bitPos & 63; // Bit position within long

			// Accumulate bits to clear
			long mask = (1L << b);

			// Check if p is small enough to have multiple occurrences
			// that is p < windowRange/2 = windowSize
			if (p.compareTo(windowSize_) < 0) {
				// Small prime: multiple odd multiples in window
				long pLong = p.longValue();
				long pos = bitPos + pLong; // Use long here to avoid overflow in loop

				// first occurrence appear before the first half
				while (pos < windowSize) {
					int nextI = (int) (pos >>> 6);
					int nextB = (int) (pos & 63);

					// Flush mask when moving to different long
					if (nextI != i) {
						updateTab(i, mask);
						i = nextI;
						mask = 0;
					}

					mask |= (1L << nextB);
					pos += pLong;
				}
			}

			// Apply final mask
			updateTab(i, mask);
		}

		/**
		 * Finds the next set bit in the window, repres produit terme à terme des partiesenting the next prime candidate.
		 * 
		 * @return bit position of next candidate, or -1 if window is exhausted
		 */
		int next() {
			int i = ++last >>> 6;
			if (i == tabLen)
				return -1;
			long v = getTab(i) & (-1L << (last & 63));

			while (v == 0) {
				if (++i == tabLen)
					return -1;
				v = getTab(i);
			}
			last = (i << 6) + Long.numberOfTrailingZeros(v);
			return last;
		}

		/**
		 * Returns the next prime number. Implements Supplier&lt;BigInteger&gt;.
		 * <p>
		 * If the current window is exhausted, slides the window forward by windowRange
		 * and continues. Each discovered prime is added to the shared primes collection
		 * and immediately used to mark its multiples in the current window.
		 * </p>
		 * 
		 * @return the next prime number
		 */
		@Override
		public UInt get() {
			UInt prime = THREE;
			if (primes.isEmpty()) {
				setStart(prime);
			} else {
				int k;
				while ((k = next()) < 0) {
					// Slide window by windowRange (128 * tab.length consecutive numbers)
					setStart(start.add(windowRange_));
				}
				// Convert bit position to actual odd number: start + 2*k
				prime = start.add(i(k << 1));
			}

			primes.add(prime);

			if (prime.compareTo(limit) <= 0)
				markMultiplesOf(prime);

			return prime;
		}
	}

	SlidingWindowSieve2 supplier = newSlidingWindowSieve(10_240_000);

	SlidingWindowSieve2 newSlidingWindowSieve(int size) {
		return new SlidingWindowSieve2(size);
	}

	@Override
	protected UInt nextPrimeImpl(UInt N) {
		UInt Q = supplier.getLastPrime();
		while (Q == null || Q.compareTo(N) <= 0) {
			Q = supplier.get();
		}
		return Q;
	}

	public static void main(String[] args) {
		new SieveGap2().run();
	}
}
