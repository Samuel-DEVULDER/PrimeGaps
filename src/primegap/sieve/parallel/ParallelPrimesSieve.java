package primegap.sieve.parallel;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.stream.IntStream;

import primegap.sieve.SieveGap;
import primegap.sieve.SlidingWindowSieve;
import primegap.util.IncreasingUInts;
import primegap.util.Java;
import primegap.util.math.UInt;

/**
 * This classes mark all prime multiples in parallel thread. Atomicity is
 * obtained via the use of a {@link VarHandle} to update the sieve table.
 * Parallelism is only started when the primes are bigger enough so that there
 * is only one bit to update per long int.
 */
public class ParallelPrimesSieve extends SlidingWindowSieve {
	public ParallelPrimesSieve(SieveGap sieve, int size, boolean doubleBuffer) {
		super(sieve, size, doubleBuffer);
	}

	@Override
	protected String name() {
		if (name == null)
			name = super.name() + "/ParallelPrimes";
		return name;
	}

	private String name;

	static final VarHandle VH = MethodHandles.arrayElementVarHandle(long[].class);

	@Override
	protected void updateTab(long[] tab, int i, long mask) {
		if ((tab[i] & mask) != mask)
			VH.getAndBitwiseOr(tab, i, mask);
	}

	@Override
	protected void doMarkAllMultiples(UInt start, long[] tab, IncreasingUInts primes, UInt limit) {
		if (tryMarkPersistent(start, tab, primes, limit))
			return;
		fillTab(tab, 0);
		if (primes.isEmpty())
			return;

		assert Java.dbgTic();

		// known = primes.stream().takeWhile(p -> p.compareTo(limit) <=
		// 0).toArray(UInt[]::new);
		// var b = known.length;

		var col = primes.upTo(limit);
		var array = col.toArray(IncreasingUInts.EMPTY);

		@SuppressWarnings("unused")
		var stream = false ? IntStream.range(0, col.size()) : Java.shuffledRange(0, col.size());
		stream.parallel().forEach(i -> markMultiplesOf(start, tab, array[i]));
		assert Java.dbg("all(parallel, ",col.size(),")=", Java.dbgToc(), "ms                  ");
	}

	@Override
	protected void markSmallPrimes(long startLow, long[] tab, UInt[] array, int count) {
		Java.shuffledRange(0, count).parallel()
				.forEach(k -> markMultiplesOfLong(startLow, tab, array[k].longValue()));
	}

	@Override
	protected void markOffsetsForward(long[] tab, int markCount) {
		int largeIdx = offsetLargeIndex < 0 ? markCount : Math.min(offsetLargeIndex, markCount);
		Java.shuffledRange(0, largeIdx).parallel().forEach(j -> {
			int p = offsetPrimes[j];
			int a = offsetValues[j] - offsetSteps[j];
			if (a < 0)
				a += p;
			offsetValues[j] = a;
			updateSeq(tab, a, windowSize, p);
		});
		IntStream.range(largeIdx, markCount).parallel().forEach(j -> {
			int p = offsetPrimes[j];
			int a = offsetValues[j] - windowSize;
			if (a < 0)
				a += p;
			offsetValues[j] = a;
			if (a < windowSize)
				updateTab(tab, a >>> 6, 1L << (a & 63));
		});
	}

	@Override
	protected void markOffsetsCurrent(long[] tab, int markCount) {
		int largeIdx = offsetLargeIndex < 0 ? markCount : Math.min(offsetLargeIndex, markCount);
		Java.shuffledRange(0, largeIdx).parallel()
				.forEach(j -> updateSeq(tab, offsetValues[j], windowSize, offsetPrimes[j]));
		IntStream.range(largeIdx, markCount).parallel().forEach(j -> {
			int a = offsetValues[j];
			if (a < windowSize)
				updateTab(tab, a >>> 6, 1L << (a & 63));
		});
	}

}
