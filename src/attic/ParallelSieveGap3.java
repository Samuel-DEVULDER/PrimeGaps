package attic;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

import primegap.sieve.SieveGap;
import primegap.sieve.SlidingWindowSieve;
import primegap.util.Java;
import primegap.util.Machine;
import primegap.util.math.UInt;

public class ParallelSieveGap3 extends SieveGap.Parallel {
	class ParallelWindowedSieve extends SlidingWindowSieve {
		static final VarHandle VH = MethodHandles.arrayElementVarHandle(long[].class);
		volatile boolean concurrent;

		public ParallelWindowedSieve(int size) {
			super(ParallelSieveGap3.this, size, false);
		}

		@Override
		protected void updateTab(long[] tab, int i, long mask) {
			if (concurrent) {
				VH.getAndBitwiseOr(tab, i, mask);
			} else {
				super.updateTab(tab, i, mask);
			}
		}

		final int nProc = Runtime.getRuntime().availableProcessors();
		final int CACHE_LINE_THRESHOLD = 512; // 8 longs × 64 bits
		final int small_thr = nProc <= 1 ? Integer.MAX_VALUE : CACHE_LINE_THRESHOLD;
		final UInt small = UInt.of(small_thr);

		protected void markAllMultiples() {
			concurrent = false;

			fillTab(tab, 0);
			long now = Machine.getCpuTimeNano();
			primes.stream().takeWhile(p -> p.compareTo(small) <= 0).forEach(p -> markMultiplesOf(start, tab, p));
			Java.dbg("small=", (Machine.getCpuTimeNano() - now) / 1e6, "ms                       ");

			concurrent = true;
			var big = primes.stream().dropWhile(p -> p.compareTo(small) <= 0)//
					.takeWhile(p -> p.compareTo(limit) <= 0).toList();
			big.parallelStream().unordered().forEach(p -> markMultiplesOf(start, tab, p));
			concurrent = false;
			Java.dbg("large=", (Machine.getCpuTimeNano() - now) / 1e6, "ms");
			// super.markAllMultiples();
		}
	}

	@Override
	protected SlidingWindowSieve newSlidingWindowSieve(int size) {
		return new ParallelWindowedSieve(size);
	}

	public static void main(String[] args) {
		new ParallelSieveGap3().run();
	}

}
