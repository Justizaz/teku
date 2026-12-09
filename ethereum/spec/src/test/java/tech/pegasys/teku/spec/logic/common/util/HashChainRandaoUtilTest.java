/*
 * Copyright (c) 2026 Consensys Incorporated. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package tech.pegasys.teku.spec.logic.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.tuweni.bytes.Bytes;
import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.infrastructure.crypto.Hash;

class HashChainRandaoUtilTest {

  // Generated using https://github.com/ctz/keccak's pure Python Keccak256 implementation:
  // Keccak256(b"HASH_CHAIN_RANDAO" + input).hexdigest() or Keccak256(mix + reveal).hexdigest().
  private static final Bytes32 ONE = Bytes32.fromHexString("0x" + "01".repeat(32));
  private static final Bytes32 TWO = Bytes32.fromHexString("0x" + "02".repeat(32));
  private static final Bytes32 COMMITMENT =
      Bytes32.fromHexString("0x8b6befd1e7f81a1acc0c469e287d3ffa0dafb683685fbbd481a6d10e1d564aa5");
  private static final Bytes32 SECOND_COMMITMENT =
      Bytes32.fromHexString("0x49dc0b53f6932b1fce9215b9ad6acb462de0b6c90d9b0714d3fded20cc3662c6");

  @Test
  void keccak256EmptyInputKnownAnswer() {
    assertThat(Hash.keccak256(Bytes.EMPTY))
        .isEqualTo(
            Bytes32.fromHexString(
                "0xc5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470"));
  }

  @Test
  void commitmentUsesExactPrefixedInputAndEthereumKeccak() {
    assertThat(HashChainRandaoUtil.HASH_CHAIN_RANDAO_DST)
        .isEqualTo(Bytes.fromHexString("0x484153485f434841494e5f52414e44414f"));
    assertThat(Bytes.concatenate(HashChainRandaoUtil.HASH_CHAIN_RANDAO_DST, ONE).size())
        .isEqualTo(49);
    assertThat(HashChainRandaoUtil.computeCommitment(ONE)).isEqualTo(COMMITMENT);
    assertThat(HashChainRandaoUtil.computeCommitment(ONE))
        .isNotEqualTo(
            Bytes32.fromHexString(
                "0x5d6f74353deaaf1554bf1fa4baf6832cdb0312c9f543ef75e4ac2d49730a5bb4"));
  }

  @Test
  void mixUsesExactOrderedInput() {
    assertThat(Bytes.concatenate(ONE, TWO).size()).isEqualTo(64);
    assertThat(HashChainRandaoUtil.computeNextMix(ONE, TWO))
        .isEqualTo(
            Bytes32.fromHexString(
                "0x346d8c96a2454213fcc0daff3c96ad0398148181b9fa6488f7ae2c0af5b20aa0"));
    assertThat(HashChainRandaoUtil.computeNextMix(TWO, ONE))
        .isEqualTo(
            Bytes32.fromHexString(
                "0x5cd53f16d699e84453c6f769b9a5bc1e927c618e3b612143cd5ae7dee1ce3087"));
  }

  @Test
  void verifyRevealRejectsZeroAndIncorrectReveals() {
    assertThat(HashChainRandaoUtil.verifyReveal(COMMITMENT, ONE)).isTrue();
    assertThat(HashChainRandaoUtil.verifyReveal(COMMITMENT, TWO)).isFalse();
    assertThat(HashChainRandaoUtil.verifyReveal(Bytes32.ZERO, Bytes32.ZERO)).isFalse();
    assertThat(
            HashChainRandaoUtil.verifyReveal(
                Bytes32.fromHexString(
                    "0x9683ca9fa36082e72d3054b09b951c51ab7ea49fd2c19d5a6c2395952939fe0b"),
                Bytes32.ZERO))
        .isFalse();
  }

  @Test
  void hashingAcceptsZeroValues() {
    assertThat(HashChainRandaoUtil.computeCommitment(Bytes32.ZERO))
        .isEqualTo(
            Bytes32.fromHexString(
                "0x9683ca9fa36082e72d3054b09b951c51ab7ea49fd2c19d5a6c2395952939fe0b"));
    assertThat(HashChainRandaoUtil.computeNextMix(Bytes32.ZERO, Bytes32.ZERO))
        .isEqualTo(
            Bytes32.fromHexString(
                "0xad3228b676f7d3cd4284a5443f17f1962b36e491b30a40b2405849e597ba5fb5"));
  }

  @Test
  void verifiesMultiLinkChainInReverse() {
    assertThat(HashChainRandaoUtil.computeCommitment(COMMITMENT)).isEqualTo(SECOND_COMMITMENT);
    assertThat(HashChainRandaoUtil.verifyReveal(SECOND_COMMITMENT, COMMITMENT)).isTrue();
    assertThat(HashChainRandaoUtil.verifyReveal(COMMITMENT, ONE)).isTrue();
    assertThat(HashChainRandaoUtil.verifyReveal(SECOND_COMMITMENT, ONE)).isFalse();
  }
}