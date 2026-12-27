package primegap.sieve;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import primegap.IterativePrimeGap;
import primegap.util.Machine;
import primegap.util.Machine.CacheDetector.CacheInfo;
import primegap.util.NullStream;
import primegap.util.math.UInt;

/**
 * This implementation uses a sliding window sieve to find the next prime after
 * a given number N. The sieve is implemented as an AbstractSlidingWindowSieve,
 * which maintains a window of numbers and marks the multiples of known primes
 * within that window. The next prime is found by advancing the window until a
 * prime is found that is greater than N.
 *
 * The implementation also includes a mechanism to count the gaps between primes
 * and print statistics about the gaps when the program is stopped.
 */
public class SieveGap extends IterativePrimeGap {
	public SieveGap() {
		this(WindowSize.computeWs(Machine.cache.info()).seqWS());
	}
	
	public static abstract class Parallel extends SieveGap {
		protected Parallel() {
			super(WindowSize.computeWs(Machine.cache.info()).parWS());
		}		
	}

	protected SieveGap(int windowSize) {
		supplier = newSlidingWindowSieve(defaultWindowSize>0 ? defaultWindowSize : windowSize);
	}
	
	@Override
	protected void stopping(Info info) {
		PrintStream out = System.out, err = System.err;
		try {
			PrintStream ps = NullStream.instance;
			System.setOut(ps);
			System.setErr(ps);
			supplier.dispose();
		} finally {
			supplier = null;
			System.setOut(out);
			System.setErr(err);
		}
		super.stopping(info);
	}

	// 128 -> 5,232,179.3
	// 64 -> 5,861,262.1
	// 48 -> 5,913,321.2
	// 40 -> 5,904,032.0
	// 36 -> 5,386,508.0
	// 32 -> 5,973,348.8
	// 24 -> 5,519,193.2
	// 16 -> 4,522,208.0

	// 1<<19 -> 5,087,780.2
	// 1<<18 -> 6,028,986.7
	// 1<<17 -> 5,560,017.5

	public static int defaultWindowSize = -1;
	protected AbstractSlidingWindowSieve supplier;
	protected final Consumer<Integer> primeCountConsumer = this::addPrimeCount;

	@Override
	protected String name() {
		if (name == null) {
			name = "SieveGap"  + supplier.name() + (usesFastForward() ? "/FastFoward" : "");
		}
		return name;
	}

	private String name = null;

	protected void periodicInfo() {
		supplier.periodicInfo();
	}

	protected AbstractSlidingWindowSieve newSlidingWindowSieve(int windowSize) {
		return newSlidingWindowSieve(windowSize, false);
	}

	protected AbstractSlidingWindowSieve newSlidingWindowSieve(int windowSize, boolean doublBuffer) {
		return new SlidingWindowSieve(this, windowSize, doublBuffer);
	}

	@Override
	protected UInt nextPrimeImpl(UInt N) {
		if (supplier == null)
			return null;
		UInt Q = supplier.getLastPrime();
		while (Q == null || Q.compareTo(N) <= 0) {
			Q = supplier.get();
		}
		return Q;
	}

	public static void main(String[] args) {
		// probeOptimalTabLen(System.out);
		new SieveGap().run();
	}

	/**
	 * Benchmarks the sieve itself across candidate tabLen values and returns the
	 * one that maximises throughput (numbers sieved per second).
	 *
	 * Strategy: for each candidate size, run N full slide cycles starting from a
	 * known position (e.g. near 10^15 to have realistic prime density), measure
	 * total elapsed time, compute numbers_covered / elapsed.
	 *
	 * This naturally captures both T_cache and T_overhead in one measurement.
	 */
	// Remplace : public static int defaultWindowSize = probeCache();
	@SuppressWarnings("resource")
	static int probeOptimalTabLen(PrintStream out) {
		out = (out != null) ? out : System.err;
		out.println("=== Probing optimal tabLen ===");

		// Candidats : 16K .. 4M longs, par octave + intermédiaire x1.5
		List<Integer> candidates = new ArrayList<>();
		for (int s = 16 * 1024; s <= 2 * 1024 * 1024; s *= 2) {
			candidates.add(s);
			candidates.add(s + s / 2);
		}
		candidates.sort(Integer::compareTo);

		final int SLIDES = 10;
		final int REPEATS = 3;

		int bestSize = candidates.get(candidates.size() / 2);
		double bestThroughput = -1;
		String name = "";

		for (int tabLen : candidates) {
			double[] samples = new double[REPEATS];

			PrintStream err = System.err, out2 = System.out;
			System.setErr(NullStream.instance);
			System.setOut(NullStream.instance);
			for (int r = 0; r < REPEATS; r++) {

				// Crée un sieve frais — bootstrap via get() jusqu'à doMarking==false
				SieveGap sieve = new SieveGap();
				name = sieve.name();
				AbstractSlidingWindowSieve sw = sieve.newSlidingWindowSieve(tabLen);
				// Consomme la 1ère fenêtre entièrement : remplit sw.primes
				// jusqu'à sqrt(windowRange), et désactive doMarking
				while (sw.doMarking) {
					sw.get();
				}
				// Vide le reste de la fenêtre courante pour partir proprement
				while (sw.next() >= 0) {
					/* drain */ }

				// === Mesure : SLIDES cycles markAllMultiples + slideWindow ===
				long t0 = System.nanoTime();
				for (int i = 0; i < SLIDES; i++) {
					sw.markAllMultiples();
					sw.fillTab(sw.tab, 0);
					sw.slideWindow();
				}
				long dt = System.nanoTime() - t0;
				sw.primes.dispose();

				long covered = (long) SLIDES * tabLen * 128L; // nombres couverts
				samples[r] = (double) covered / dt * 1e9; // nombres/s
			}

			System.setErr(err);
			System.setOut(out2);

			Arrays.sort(samples);
			double throughput = samples[REPEATS / 2];
			out.printf("%s  tabLen=%7d longs (%5d KB)  ->  %,.0f numbers/s%n", name, tabLen, tabLen * 8 / 1024,
					throughput);

			if (throughput > bestThroughput) {
				bestThroughput = throughput;
				bestSize = tabLen;
			}
		}

		out.printf("%n=> Optimal tabLen : %d longs (%d KB)%n%n", bestSize, bestSize * 8 / 1024);
		return bestSize;
	}

	/**
	 * SieveGap implementation using a double-buffered sliding window sieve.
	 * <p>
	 * This implementation uses a single sliding window sieve that is
	 * double-buffered, meaning it maintains two buffers that it alternates between
	 * for sieving. This allows it to start sieving the next window while the
	 * current window is still being processed, which can improve performance by
	 * overlapping computation and memory access.
	 * 
	 * This is actually the algorithm that performs best in practice, even compared
	 * to the more complex ones.
	 */
	public static class DB extends SieveGap {
		@Override
		protected AbstractSlidingWindowSieve newSlidingWindowSieve(int size) {
			return newSlidingWindowSieve(size, true);
		}

		public static void main(String[] args) {
			new DB().run();
		}
	}

	public static class FF extends SieveGap {
		public FF() {
			gapCounts = null;
		}

		@Override
		protected UInt fastForward(UInt P, int gap) {
			return supplier.fastForward(P, gap, primeCountConsumer);
		}

		public static void main(String[] args) {
			new FF().run();
		}

		static public class DB extends FF {
			@Override
			protected AbstractSlidingWindowSieve newSlidingWindowSieve(int size) {
				return newSlidingWindowSieve(size, true);
			}

			public static void main(String[] args) {
				new DB().run();
			}
		}
	}
	
	protected GapInfo newGapInfo(UInt prime, int gap) {
		return new GapInfo(prime, gap, gapCounts!=null || !supplier.primes.isFull());
	}


    /**
     * Immutable computed window sizes.
     *
     * @param seqWS    optimal window size for sequential execution
     * @param parWS    optimal window size for parallel execution
     * @param bestMode "Sequential" or "Parallel"
     * @param bestWs   the window size to use (seqWs or parWs)
     */
    public record WindowSize(int seqWS, int parWS, Mode bestMode, int bestWs) {
    	enum Mode { SEQUENTIAL, PARALLEL }
    	
    	static int size = Long.BYTES;

        /**
         * Returns the human-readable size of the sequential window.
         */
        public String seqSize() {
            return human(seqWS * size);
        }

        /**
         * Returns the human-readable size of the parallel window.
         */
        public String parSize() {
            return human(parWS * size);
        }

        /**
         * Returns the human-readable size of the best window.
         */
        public String bestSize() {
            return human(bestWs * size);
        }

    	String human(long l) {
    		return Machine.CacheDetector.human(l);
    	}

	    /**
	     * Computes optimal window sizes from the given cache information.
	     *
	     * @param info cache topology previously obtained from {@link #info()}
	     * @return computed window sizes and recommended execution mode
	     */
	    public static WindowSize computeWs(CacheInfo info) {
	        int seq = (int)(info.l2Bytes() / (size * info.cpuCount()));
	        int par = (int)(info.llcBytes() / size);
	        Mode bestMode = info.cpuCount() > 4 ? Mode.PARALLEL : Mode.SEQUENTIAL;
	        int bestWs = info.cpuCount() > 4 ? par : seq;
	        return new WindowSize(seq, par, bestMode, bestWs);
	    }
    }
}
