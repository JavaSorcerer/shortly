package com.shortly.shared.base62;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Base62CodecTest {

    @Test
    void encodesZeroAsSingleZeroDigit() {
        assertThat(Base62Codec.encode(0)).isEqualTo("0");
    }

    @Test
    void decodesZeroDigitToZero() {
        assertThat(Base62Codec.decode("0")).isZero();
    }

    @Test
    void encodesMaxLongValue() {
        // Long.MAX_VALUE = 9223372036854775807 -> "AzL8n0Y58m7" (11 symbols)
        assertThat(Base62Codec.encode(Long.MAX_VALUE)).isEqualTo("AzL8n0Y58m7");
    }

    @Test
    void decodesMaxLongValueCode() {
        assertThat(Base62Codec.decode("AzL8n0Y58m7")).isEqualTo(Long.MAX_VALUE);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 9, 10, 61, 62, 125, 3843, 3844, 238327, 238328, 125_000, Long.MAX_VALUE})
    void roundTripRecoversOriginalId(long id) {
        assertThat(Base62Codec.decode(Base62Codec.encode(id))).isEqualTo(id);
    }

    @Test
    void exampleFromDocsEncodesTo21() {
        // docs/requirements.md §3.1: Base62(125) = "21"
        assertThat(Base62Codec.encode(125)).isEqualTo("21");
        assertThat(Base62Codec.decode("21")).isEqualTo(125L);
    }

    @Test
    void codesAreCaseSensitive() {
        assertThat(Base62Codec.decode("2l")).isNotEqualTo(Base62Codec.decode("2L"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "021", "00", "a b", "a+b", "a-b", "A_", "é", "2L!", "2L "})
    void rejectsNonCanonicalOrInvalidCodes(String code) {
        assertThatThrownBy(() -> Base62Codec.decode(code))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullCode() {
        assertThatThrownBy(() -> Base62Codec.decode(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsOverflowingCode() {
        // 62^11 = 2193695064037785600 > ...; a code beyond Long.MAX_VALUE overflows
        assertThatThrownBy(() -> Base62Codec.decode("zzzzzzzzzzzz"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("overflow");
    }

    @Test
    void rejectsNegativeId() {
        assertThatThrownBy(() -> Base62Codec.encode(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
