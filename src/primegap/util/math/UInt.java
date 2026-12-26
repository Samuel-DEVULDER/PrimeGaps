package primegap.util.math;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Minimal immutable unsigned arbitrary-precision integer abstraction used by
 * the prime-gap engine.
 * <p>
 * Values are represented as a little-endian sequence of unsigned 64-bit limbs.
 * Zero is represented by the stateless {@link #ZERO} singleton; every other
 * value is a {@link LinkedUInt}. A {@code long} passed to a factory or
 * operation is interpreted as an unsigned 64-bit pattern.
 */
public interface UInt extends Comparable<UInt> {

	/** The canonical zero value. */
	UInt ZERO = new UInt() {
		@Override
		public int signum() {
			return 0;
		}

		@Override
		public long low() {
			return 0L;
		}

		@Override
		public UInt high() {
			return this;
		}

		@Override
		public int bitLength() {
			return 0;
		}

		@Override
		public boolean testBit(int bit) {
			if (bit < 0)
				throw new ArithmeticException("Negative bit address");
			return false;
		}

		@Override
		public UInt add(UInt other) {
			Objects.requireNonNull(other, "other");
			return other;
		}

		@Override
		public UInt add(long value) {
			return UInt.of(value);
		}

		@Override
		public UInt subtract(UInt other) {
			Objects.requireNonNull(other, "other");
			if (other.signum() == 0)
				return this;
			throw new ArithmeticException("negative result");
		}

		@Override
		public UInt subtract(long value) {
			if (value == 0L)
				return this;
			throw new ArithmeticException("negative result");
		}

		@Override
		public UInt shiftLeft(int bits) {
			if (bits < 0)
				throw new IllegalArgumentException("negative shift: " + bits);
			return this;
		}

		@Override
		public UInt shiftRight(int bits) {
			if (bits < 0)
				throw new IllegalArgumentException("negative shift: " + bits);
			return this;
		}

		@Override
		public long mod(long divisor) {
			if (divisor == 0L)
				throw new ArithmeticException("/ by zero");
			return 0L;
		}

		@Override
		public UInt remainder(UInt divisor) {
			Objects.requireNonNull(divisor, "divisor");
			if (divisor.signum() == 0)
				throw new ArithmeticException("divisor == 0");
			return this;
		}

		@Override
		public UInt sqrt() {
			return this;
		}

		@Override
		public long longValue() {
			return 0L;
		}

		@Override
		public long longValueExact() {
			return 0L;
		}

		@Override
		public double doubleValue() {
			return 0.0;
		}

		@Override
		public BigInteger toBigInteger() {
			return BigInteger.ZERO;
		}

		@Override
		public int compareTo(UInt other) {
			Objects.requireNonNull(other, "other");
			return other.signum() == 0 ? 0 : -1;
		}

		@Override
		public boolean equals(Object obj) {
			return obj instanceof UInt other && other.signum() == 0;
		}

		@Override
		public int hashCode() {
			return 0;
		}

		@Override
		public String toString() {
			return "0";
		}
	};

	/** Wraps an unsigned 64-bit value (the bit pattern of {@code value}). */
	static UInt of(long value) {
		return value == 0L ? ZERO : new LinkedUInt(value, ZERO);
	}

	/**
	 * Builds a value from a high limb and a low unsigned 64-bit limb.
	 *
	 * @param high higher limbs; must not be {@code null}
	 * @param low  low limb, interpreted as unsigned
	 * @return the canonical {@code UInt} value
	 */
	static UInt of(UInt high, long low) {
		Objects.requireNonNull(high, "high");
		if (high.signum() == 0 && low == 0L)
			return ZERO;
		return new LinkedUInt(low, high);
	}

	/**
	 * Converts a non-negative {@link BigInteger}. This is a cold boundary method
	 * for interoperability with APIs that still require {@code BigInteger}.
	 */
	static UInt of(BigInteger value) {
		Objects.requireNonNull(value, "value");
		if (value.signum() < 0)
			throw new IllegalArgumentException("negative value: " + value);
		if (value.signum() == 0)
			return ZERO;
		long low = value.longValue();
		BigInteger rest = value.shiftRight(Long.SIZE);
		return of(of(rest), low);
	}

	/** Returns 0 for zero, 1 for every positive value. */
	int signum();

	/** Returns the low 64 bits as an unsigned bit pattern. */
	long low();

	/** Returns the higher limbs, or {@link #ZERO} when there is none. */
	UInt high();

	/** Number of bits in the minimal two's-complement-free binary representation. */
	int bitLength();

	/** Tests bit {@code bit}, where bit 0 is the least significant bit. */
	boolean testBit(int bit);

	/** Adds another value. */
	UInt add(UInt other);

	/** Adds an unsigned 64-bit value without allocating a temporary {@code UInt}. */
	UInt add(long value);

	/**
	 * Subtracts another value.
	 *
	 * @throws ArithmeticException if the result would be negative
	 */
	UInt subtract(UInt other);

	/**
	 * Subtracts an unsigned 64-bit value.
	 *
	 * @throws ArithmeticException if the result would be negative
	 */
	UInt subtract(long value);

	/** Shifts left by {@code bits}, growing the number of limbs as needed. */
	UInt shiftLeft(int bits);

	/** Shifts right by {@code bits} (logical, floor division by 2^bits). */
	UInt shiftRight(int bits);

	/**
	 * Returns the unsigned remainder modulo a 64-bit divisor.
	 *
	 * @param divisor non-zero divisor, interpreted as unsigned
	 */
	long mod(long divisor);

	/**
	 * Returns the remainder divided by another value.
	 *
	 * @throws ArithmeticException if {@code divisor} is zero
	 */
	UInt remainder(UInt divisor);

	/** Returns the integer square root (floor). */
	UInt sqrt();

	/** Returns the low 64 bits, truncating like {@link BigInteger#longValue()}. */
	long longValue();

	/**
	 * Returns the exact value as a non-negative {@code long}.
	 *
	 * @throws ArithmeticException if the value does not fit in 63 bits
	 */
	long longValueExact();

	/** Converts to {@code double}, rounding as {@link BigInteger#doubleValue()}. */
	double doubleValue();

	/** Converts to {@link BigInteger} at a cold boundary. */
	BigInteger toBigInteger();
}
