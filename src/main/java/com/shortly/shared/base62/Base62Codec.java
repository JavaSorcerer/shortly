package com.shortly.shared.base62;

/**
 * Stateless Base62 codec for numeric link IDs.
 *
 * <p>Alphabet (in index order): {@code 0-9}, {@code A-Z}, {@code a-z}. Encoding is the
 * unsigned positional representation of a non-negative {@code long}; it is deterministic
 * and lossless, so short codes never have to be stored (docs/architecture.md §6).
 *
 * <p>{@link #decode(String)} accepts only canonical codes: re-encoding the decoded value
 * must reproduce the input exactly (e.g. {@code "021"} is rejected).
 */
public final class Base62Codec {

    private static final String ALPHABET =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int BASE = ALPHABET.length();

    private Base62Codec() {
    }

    /**
     * Encodes a non-negative numeric ID into its canonical Base62 form.
     *
     * @throws IllegalArgumentException if {@code id} is negative
     */
    public static String encode(long id) {
        if (id < 0) {
            throw new IllegalArgumentException("ID must be non-negative: " + id);
        }
        if (id == 0) {
            return "0";
        }
        StringBuilder digits = new StringBuilder();
        long value = id;
        while (value > 0) {
            digits.append(ALPHABET.charAt((int) (value % BASE)));
            value /= BASE;
        }
        return digits.reverse().toString();
    }

    /**
     * Decodes a canonical Base62 code back into its numeric ID.
     *
     * @throws IllegalArgumentException if the code is {@code null}, empty, contains a
     *         symbol outside the alphabet, overflows a {@code long}, or is not in
     *         canonical form (e.g. {@code "021"})
     */
    public static long decode(String code) {
        if (code == null || code.isEmpty()) {
            throw new IllegalArgumentException("Code must not be null or empty");
        }
        long value = 0;
        for (int i = 0; i < code.length(); i++) {
            int digit = ALPHABET.indexOf(code.charAt(i));
            if (digit < 0) {
                throw new IllegalArgumentException(
                        "Invalid Base62 symbol at index " + i + " in code: " + code);
            }
            if (value > (Long.MAX_VALUE - digit) / BASE) {
                throw new IllegalArgumentException("Code overflows a long: " + code);
            }
            value = value * BASE + digit;
        }
        if (!encode(value).equals(code)) {
            throw new IllegalArgumentException("Code is not in canonical form: " + code);
        }
        return value;
    }
}
