package primegap.util.math;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Canonical non-zero {@link UInt} implementation backed by a low unsigned
 * 64-bit limb and the higher limbs ({@link UInt#ZERO} when there is only one
 * limb).
 */
record LinkedUInt(long low, UInt high) implements UInt {
	private static final BigInteger TWO_POW_64 = BigInteger.ONE.shiftLeft(Long.SIZE);

	LinkedUInt {
		Objects.requireNonNull(high, "high");
		if (high.signum() < 0)
			throw new IllegalArgumentException("negative high limb");
		if (high.signum() == 0 && low == 0L)
			throw new IllegalArgumentException("non-canonical zero");
	}

	@Override
	public int signum() {
		return 1;
	}

	@Override
	public int bitLength() {
		if (high.signum() == 0)
			return Long.SIZE - Long.numberOfLeadingZeros(low);
		return high.bitLength() + Long.SIZE;
	}

	@Override
	public boolean testBit(int bit) {
		if (bit < 0)
			throw new ArithmeticException("Negative bit address");
		if (bit < Long.SIZE)
			return (low & (1L << bit)) != 0L;
		return high.testBit(bit - Long.SIZE);
	}

	@Override
	public UInt add(UInt other) {
		Objects.requireNonNull(other, "other");
		if (other.signum() == 0)
			return this;
		long r = low + other.low();
		boolean carry = Long.compareUnsigned(r, low) < 0;
		UInt h = high.add(other.high());
		if (carry)
			h = h.add(1L);
		return UInt.of(h, r);
	}

	@Override
	public UInt add(long value) {
		if (value == 0L)
			return this;
		long r = low + value;
		boolean carry = Long.compareUnsigned(r, low) < 0;
		UInt h = carry ? high.add(1L) : high;
		return UInt.of(h, r);
	}

	@Override
	public UInt subtract(UInt other) {
		Objects.requireNonNull(other, "other");
		if (other.signum() == 0)
			return this;
		if (compareTo(other) < 0)
			throw new ArithmeticException("negative result");
		long otherLow = other.low();
		long r = low - otherLow;
		boolean borrow = Long.compareUnsigned(low, otherLow) < 0;
		UInt h = high.subtract(other.high());
		if (borrow)
			h = h.subtract(1L);
		return UInt.of(h, r);
	}

	@Override
	public UInt subtract(long value) {
		if (value == 0L)
			return this;
		long r = low - value;
		boolean borrow = Long.compareUnsigned(low, value) < 0;
		UInt h = high;
		if (borrow) {
			if (h.signum() == 0)
				throw new ArithmeticException("negative result");
			h = h.subtract(1L);
		}
		return UInt.of(h, r);
	}

	@Override
	public UInt shiftLeft(int bits) {
		if (bits < 0)
			throw new IllegalArgumentException("negative shift: " + bits);
		if (bits == 0)
			return this;
		if (bits < Long.SIZE) {
			long newLow = low << bits;
			long carry = low >>> (Long.SIZE - bits);
			UInt h = high.shiftLeft(bits);
			if (carry != 0L)
				h = h.add(carry);
			return UInt.of(h, newLow);
		}
		return UInt.of(shiftLeft(bits - Long.SIZE), 0L);
	}

	@Override
	public UInt shiftRight(int bits) {
		if (bits < 0)
			throw new IllegalArgumentException("negative shift: " + bits);
		if (bits == 0)
			return this;
		if (bits < Long.SIZE) {
			long newLow = low >>> bits;
			long carry = high.low() << (Long.SIZE - bits);
			UInt h = high.shiftRight(bits);
			return UInt.of(h, newLow | carry);
		}
		return high.shiftRight(bits - Long.SIZE);
	}

	@Override
	public long mod(long divisor) {
		if (divisor == 0L)
			throw new ArithmeticException("/ by zero");
		if ((divisor & (divisor - 1L)) == 0L)
			return low & (divisor - 1L);
		if (high.signum() == 0)
			return Long.remainderUnsigned(low, divisor);
		long pow2_64 = Long.remainderUnsigned(-divisor, divisor);
		long rem = mulMod(high.mod(divisor), pow2_64, divisor);
		return addMod(rem, Long.remainderUnsigned(low, divisor), divisor);
	}

	@Override
	public UInt remainder(UInt divisor) {
		Objects.requireNonNull(divisor, "divisor");
		if (divisor.signum() == 0)
			throw new ArithmeticException("divisor == 0");
		if (divisor.high().signum() == 0)
			return UInt.of(mod(divisor.low()));
		return UInt.of(toBigInteger().remainder(divisor.toBigInteger()));
	}

	@Override
	public UInt sqrt() {
		if (high.signum() != 0)
			return UInt.of(toBigInteger().sqrt());
		long n = low;
		long x = (long) Math.sqrt(doubleValue());
		while (x > 0L && squareCompare(x, n) > 0)
			--x;
		while (squareCompare(x + 1L, n) <= 0)
			++x;
		return UInt.of(x);
	}

	/** Compares x^2 to n, both unsigned 64-bit values. */
	private static int squareCompare(long x, long n) {
		long hi = Math.unsignedMultiplyHigh(x, x);
		if (hi != 0L)
			return 1;
		return Long.compareUnsigned(x * x, n);
	}

	/** (a + b) mod m for unsigned a, b < m. */
	private static long addMod(long a, long b, long m) {
		long s = a + b;
		if (Long.compareUnsigned(s, a) < 0 || Long.compareUnsigned(s, m) >= 0)
			return s - m;
		return s;
	}

	/** (a * b) mod m for unsigned a, b < m. */
	private static long mulMod(long a, long b, long m) {
		if (a == 0L || b == 0L)
			return 0L;
		long hi = Math.unsignedMultiplyHigh(a, b);
		long lo = a * b;
		return reduce128(hi, lo, m);
	}

	/** (hi * 2^64 + lo) mod m, where hi < m. */
	private static long reduce128(long hi, long lo, long m) {
		if (hi == 0L)
			return Long.remainderUnsigned(lo, m);
		long pow2_64 = Long.remainderUnsigned(-m, m);
		long reducedHi = mulMod(hi, pow2_64, m);
		return addMod(reducedHi, Long.remainderUnsigned(lo, m), m);
	}

	@Override
	public long longValue() {
		return low;
	}

	@Override
	public long longValueExact() {
		if (bitLength() > Long.SIZE - 1)
			throw new ArithmeticException("value out of long range");
		return low;
	}

	@Override
	public double doubleValue() {
		if (high.signum() == 0) {
			if (low >= 0L)
				return (double) low;
			// Unsigned [2^63, 2^64): ulp is 2^11, and both operands are exact.
			return (double) (low >>> 11) * 2048.0 + (double) (low & 2047L);
		}
		return toBigInteger().doubleValue();
	}

	@Override
	public BigInteger toBigInteger() {
		if (high.signum() == 0)
			return unsignedBig(low);
		return high.toBigInteger().shiftLeft(Long.SIZE).add(unsignedBig(low));
	}

	private static BigInteger unsignedBig(long value) {
		if (value >= 0L)
			return BigInteger.valueOf(value);
		return BigInteger.valueOf(value).add(TWO_POW_64);
	}

	@Override
	public int compareTo(UInt other) {
		Objects.requireNonNull(other, "other");
		int cmp = high.compareTo(other.high());
		if (cmp != 0)
			return cmp;
		return Long.compareUnsigned(low, other.low());
	}

	@Override
	public String toString() {
		if (high.signum() == 0)
			return Long.toUnsignedString(low);
		return toBigInteger().toString();
	}
}
