package primegap.util.math;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Canonical non-zero single-limb {@link UInt} implementation.
 * <p>
 * Values in this class are restricted to {@code [1, 2^64 - 1]}; the high limb
 * is always {@link UInt#ZERO}. Multi-limb values use {@link LinkedUInt}.
 */
record UInt64(long low) implements UInt {
	private static final BigInteger TWO_POW_64 = BigInteger.ONE.shiftLeft(Long.SIZE);

	UInt64 {
		if (low == 0L)
			throw new IllegalArgumentException("non-canonical zero");
	}

	@Override
	public int signum() {
		return 1;
	}

	@Override
	public UInt high() {
		return UInt.ZERO;
	}

	@Override
	public int bitLength() {
		return Long.SIZE - Long.numberOfLeadingZeros(low);
	}

	@Override
	public boolean testBit(int bit) {
		if (bit < 0)
			throw new ArithmeticException("Negative bit address");
		return bit < Long.SIZE && (low & (1L << bit)) != 0L;
	}

	@Override
	public UInt add(UInt other) {
		Objects.requireNonNull(other, "other");
		if (other.signum() == 0)
			return this;
		long r = low + other.low();
		boolean carry = Long.compareUnsigned(r, low) < 0;
		UInt h = other.high();
		if (carry)
			h = h.add(1L);
		return UInt.of(h, r);
	}

	@Override
	public UInt add(long value) {
		if (value == 0L)
			return this;
		long r = low + value;
		if (Long.compareUnsigned(r, low) < 0)
			return UInt.of(UInt.of(1L), r);
		return UInt.of(r);
	}

	@Override
	public UInt subtract(UInt other) {
		Objects.requireNonNull(other, "other");
		if (other.signum() == 0)
			return this;
		long otherLow = other.low();
		if (other.high().signum() != 0 || Long.compareUnsigned(low, otherLow) < 0)
			throw new ArithmeticException("negative result");
		return UInt.of(low - otherLow);
	}

	@Override
	public UInt subtract(long value) {
		if (value == 0L)
			return this;
		if (Long.compareUnsigned(low, value) < 0)
			throw new ArithmeticException("negative result");
		return UInt.of(low - value);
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
			if (carry == 0L)
				return UInt.of(newLow);
			return UInt.of(UInt.of(carry), newLow);
		}
		return UInt.of(shiftLeft(bits - Long.SIZE), 0L);
	}

	@Override
	public UInt shiftRight(int bits) {
		if (bits < 0)
			throw new IllegalArgumentException("negative shift: " + bits);
		if (bits == 0)
			return this;
		if (bits < Long.SIZE)
			return UInt.of(low >>> bits);
		return UInt.ZERO;
	}

	@Override
	public long mod(long divisor) {
		if (divisor == 0L)
			throw new ArithmeticException("/ by zero");
		if ((divisor & (divisor - 1L)) == 0L)
			return low & (divisor - 1L);
		return Long.remainderUnsigned(low, divisor);
	}

	@Override
	public UInt remainder(UInt divisor) {
		Objects.requireNonNull(divisor, "divisor");
		if (divisor.signum() == 0)
			throw new ArithmeticException("divisor == 0");
		if (divisor.high().signum() == 0)
			return UInt.of(mod(divisor.low()));
		// Any multi-limb divisor is strictly greater than this single-limb value.
		return this;
	}

	@Override
	public UInt sqrt() {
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

	@Override
	public long longValue() {
		return low;
	}

	@Override
	public long longValueExact() {
		if (low < 0L)
			throw new ArithmeticException("value out of long range");
		return low;
	}

	@Override
	public double doubleValue() {
		if (low >= 0L)
			return (double) low;
		// Unsigned [2^63, 2^64): ulp is 2^11, and both operands are exact.
		return (double) (low >>> 11) * 2048.0 + (double) (low & 2047L);
	}

	@Override
	public BigInteger toBigInteger() {
		return unsignedBig(low);
	}

	static BigInteger unsignedBig(long value) {
		if (value >= 0L)
			return BigInteger.valueOf(value);
		return BigInteger.valueOf(value).add(TWO_POW_64);
	}

	@Override
	public int compareTo(UInt other) {
		Objects.requireNonNull(other, "other");
		if (other.high().signum() != 0)
			return -1;
		return Long.compareUnsigned(low, other.low());
	}

	@Override
	public String toString() {
		return Long.toUnsignedString(low);
	}
}
