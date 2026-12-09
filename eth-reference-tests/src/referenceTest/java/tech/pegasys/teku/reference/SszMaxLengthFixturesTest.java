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

package tech.pegasys.teku.reference;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tech.pegasys.teku.ethtests.finder.TestDefinition;
import tech.pegasys.teku.infrastructure.ssz.sos.SszDeserializeException;
import tech.pegasys.teku.infrastructure.ssz.sos.SszMaxLengthExceededException;

class SszMaxLengthFixturesTest {

  private static final TestDefinition LISTED =
      new TestDefinition("gloas", "minimal", "operations/attestation", "invalid_too_many", "x");
  private static final TestDefinition UNLISTED =
      new TestDefinition("gloas", "minimal", "operations/attestation", "valid", "y");
  private static final Set<String> LIST =
      Set.of("gloas - minimal - operations/attestation - invalid_too_many");

  private final SszMaxLengthFixtures fixtures = new SszMaxLengthFixtures(LIST);

  @ParameterizedTest
  @CsvSource({
    "gloas, networking/gossip_beacon_block, gossip_beacon_block__reject_too_many_attestations",
    "eip8321, networking/gossip_beacon_block, gossip_beacon_block__reject_too_many_attestations",
    "eip8321, networking/gossip_execution_payload_envelope, gossip_execution_payload_envelope__reject_too_many_withdrawals",
    "eip8321, operations/parent_execution_payload, invalid_too_many_builder_deposit_requests",
    "eip8321, sanity/blocks, invalid_too_many_payload_attestations"
  })
  void actualFixtureAllowlistRecognizesLimitRejection(
      final String fork, final String type, final String name) {
    final TestDefinition definition = new TestDefinition(fork, "mainnet", type, name, "x");
    assertThatNoException()
        .isThrownBy(
            () ->
                SszMaxLengthFixtures.REJECTED_BY_SSZ_LIMITS.run(
                    definition,
                    __ -> {
                      throw new SszMaxLengthExceededException("List", 9, 8);
                    }));
  }

  @ParameterizedTest
  @CsvSource({
    "networking/gossip_beacon_block, gossip_beacon_block__reject_too_many_attestations",
    "networking/gossip_execution_payload_envelope, gossip_execution_payload_envelope__reject_too_many_withdrawals",
    "operations/attester_slashing, invalid_too_many_attesting_indices",
    "operations/parent_execution_payload, invalid_too_many_builder_deposit_requests",
    "sanity/blocks, invalid_too_many_payload_attestations"
  })
  void minimalFixtureRecognizesOnlyLimitRejection(final String type, final String name) {
    final TestDefinition definition = new TestDefinition("eip8321", "minimal", type, name, "x");
    assertThatNoException()
        .isThrownBy(
            () ->
                SszMaxLengthFixtures.REJECTED_BY_SSZ_LIMITS.run(
                    definition,
                    __ -> {
                      throw new SszMaxLengthExceededException("List", 9, 8);
                    }));
    assertThatThrownBy(
            () ->
                SszMaxLengthFixtures.REJECTED_BY_SSZ_LIMITS.run(
                    definition,
                    __ -> {
                      throw new SszDeserializeException("malformed SSZ");
                    }))
        .isExactlyInstanceOf(SszDeserializeException.class);
  }

  @Test
  void listedFixturePassesWhenRejectedByLimit() {
    assertThatNoException()
        .isThrownBy(
            () ->
                fixtures.run(
                    LISTED,
                    __ -> {
                      throw new SszMaxLengthExceededException("List", 9, 8);
                    }));
  }

  @Test
  void listedFixtureFailsWhenNoLongerRejectedByLimit() {
    assertThatThrownBy(() -> fixtures.run(LISTED, __ -> {}))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("invalid_too_many")
        .hasMessageContaining("remove");
  }

  @Test
  void listedFixtureStillFailsOnOtherErrors() {
    assertThatThrownBy(
            () ->
                fixtures.run(
                    LISTED,
                    __ -> {
                      throw new IllegalStateException("boom");
                    }))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void unlistedFixtureFailsWhenRejectedByLimit() {
    assertThatThrownBy(
            () ->
                fixtures.run(
                    UNLISTED,
                    __ -> {
                      throw new SszMaxLengthExceededException("List", 9, 8);
                    }))
        .isInstanceOf(SszMaxLengthExceededException.class);
  }

  @Test
  void unlistedFixtureRunsNormally() {
    assertThatNoException().isThrownBy(() -> fixtures.run(UNLISTED, __ -> {}));
  }
}
