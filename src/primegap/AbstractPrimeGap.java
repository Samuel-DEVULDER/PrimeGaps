package primegap;

import java.util.Locale;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import primegap.util.Java;
import primegap.util.Machine;
import primegap.util.MillerRabin;
import primegap.util.math.UInt;

/**
 * Base class for prime gap search implementations. It provides common utilities
 * such as primality testing and next prime generation, as well as a framework
 * for tracking the performance of the search.
 */
public abstract class AbstractPrimeGap {
	protected boolean running(int gap) {

		return gap <= 464 * 2; // 464;
	}

	static protected UInt v(long l) {
		return UInt.of(l);
	}

	static protected UInt TWO = v(2), ONE = v(1), ZERO = v(0);

	/**
	 * Returns {@code Q - P} as an int, for {@code Q >= P}. Uses a primitive fast
	 * path when both values share the same high limbs (common for close primes,
	 * including large ones) to avoid allocating a UInt on the hot path.
	 */
	static protected int gapBetween(UInt P, UInt Q) {
		assert Q.compareTo(P) >= 0 : "Q < P: " + Q + " < " + P;
		UInt qh = Q.high();
		UInt ph = P.high();
		if (qh == ph || qh.equals(ph))
			return Math.toIntExact(Q.low() - P.low());
		return Math.toIntExact(Q.subtract(P).longValueExact());
	}

	static protected void printf(String fmt, Object... args) {
		System.out.printf(Locale.ENGLISH, fmt, args);
	}

	public final int MILLER_RABIN_PASSES = 5;

	public boolean isPrime(UInt N) {
		if (N.bitLength() <= 63)
			return MillerRabin.instance.isPrime(N.longValue(), false);
		return N.toBigInteger().isProbablePrime(MILLER_RABIN_PASSES);
	}

	/**
	 * Threa-safe
	 * 
	 * @return
	 * @param N
	 */
	protected final UInt nextPrime(UInt N) {
		UInt P = nextPrimeImpl(N);
		addPrimeCount(1);
		return P;
	}

	/**
	 * default implementation using BigInteger's nextProbablePrime, which is
	 * thread-safe.
	 * 
	 * @param N a number
	 * @return the next prime greater than N
	 */
	protected UInt nextPrimeImpl(UInt N) {
		return UInt.of(N.toBigInteger().nextProbablePrime());
	}

	protected UInt prevPrime(UInt N) {
		if (isPrime(N))
			return N;

		UInt P = N;
		// find *a* prime before N
		for (UInt K = v(2); P.compareTo(N) >= 0; K = K.shiftLeft(1)) {
			P = nextPrimeImpl(N.subtract(K));
		}
		// find the *last* one before N
		for (UInt Q = nextPrimeImpl(P); Q.compareTo(N) < 0; Q = nextPrimeImpl(Q)) {
			P = Q;
		}
		return P;
	}

	protected abstract UInt find(int gap, UInt after);

	// --- Prime discovery rate tracking ---
	private long primesCount = 0;

	synchronized protected void addPrimeCount(int num) {
		primesCount += num;
	}

	synchronized public long getPrimesCount() {
		return primesCount;
	}

	protected record Info(long time, UInt lastP, double best_merit, UInt best_P) {
	};

	protected void stopping(Info info) {
	}

	protected String name() {
		if (name == null) {
			Class<?> cls = this.getClass();
			while (cls.getEnclosingClass() != null)
				cls = cls.getEnclosingClass();

			name = cls.getSimpleName();
		}
		return name;
	}

	private String name;

	/** callback */
	protected void periodicHook() {
		periodicInfo();
	}

	protected void periodicInfo() {
		long secs = runtimeMillis() / 1000;
		Java.dbg("time=", Java.toString(secs), "s, ", Java.toString(getPrimesCount() / secs), "p/s", Java.CEOL, Java.CR);
	}

	long startTime;

	public long runtimeMillis() {
		return System.currentTimeMillis() - startTime;
	}

	protected void searchGaps() {
		ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

		UInt P = v(2), best_P = P;
		long total = 0;
		double prev = 1;
		double best_merit = 0;
		startTime = runtimeMillis();

		try {
			Machine.preventSleep();

			long period = Java.isTTY ? 3L : 30L;
			long offset = Java.isTTY ? 0L : 10L;
			scheduler.scheduleAtFixedRate(this::periodicHook, offset, period, TimeUnit.SECONDS);
			for (int gap = 2; running(gap); gap += 2) {
				printf("%s: Searching gap >= %s...", name(), gap);

				long time = System.nanoTime();
				UInt P_ = find(gap, P);
				time = System.nanoTime() - time;

				total += time;
				if (P_ == null)
					break;

				UInt Q = nextPrimeImpl(P_);
				int gap2 = gapBetween(P_, Q);
				foundGap(gap2, P_, Q);

				synchronized (this) {
					String blank = Java.CEOL;
					printf("found.%s%s%n", blank, "\b".repeat(blank.length()));
					printf(">> %d%n + %s%n = %s%n", gap2, Java.toString(P_), Java.toString(Q));
				}
				assert isValid(P_, gap2)
						: "P=" + P_ + " found-gap=" + gap2 + " searched-gap=" + gap + " gapPrimes=" + prime2Gap;

				double p = (P = P_).doubleValue();
				double merit = gap2 / Math.log(p);
				String merit_pfx = "";
				if (merit > best_merit) {
					best_merit = merit;
					best_P = P;
					merit_pfx = "+";
				}

				// Compute average prime discovery rate
				String rateStr = Java.toString((long) ((getPrimesCount() * 1e9) / total));

				printf("%.3fs (tot=%s), %d bits, %d digits, " + "x%.2g prev, %s%.2f merit, ~%g, %s p/s.\n", time / 1e9,
						Java.toWDHMS(total / 1e9), P.bitLength(), P.toString().length(), p / prev, merit_pfx, merit, p,
						rateStr);

				gap = gap2;
				prev = p;
				P = Q;
			}
		} finally {
			scheduler.shutdown();
			Machine.allowSleep();
			stopping(new Info(total, P, best_merit, best_P));
		}
	}

	protected void foundGap(int gap, UInt p, UInt q) {
	}

	protected boolean isValid(UInt p, int gap) {
		Integer old = prime2Gap.put(p, gap);
		boolean ok = old == null ? p.compareTo(prime2Gap.lastKey()) == 0 : old.equals(gap);
		return ok;
	}

	static TreeMap<UInt, Integer> prime2Gap = new TreeMap<>();
	static {
		prime2Gap.put(TWO, 1);
	}

	protected void run() {
		searchGaps();
	}
}
