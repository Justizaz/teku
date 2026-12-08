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

package tech.pegasys.teku.reference.phase0.gossip;

import static tech.pegasys.teku.infrastructure.async.SafeFutureAssert.safeJoin;
import static tech.pegasys.teku.reference.TestDataUtils.createAnchorFromState;
import static tech.pegasys.teku.reference.TestDataUtils.loadSsz;
import static tech.pegasys.teku.reference.TestDataUtils.loadYaml;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import tech.pegasys.teku.ethtests.finder.TestDefinition;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.reference.TestExecutor;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.SpecMilestone;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.Fork;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.statetransition.validation.InternalValidationResult;
import tech.pegasys.teku.statetransition.validation.RandaoCommitmentRegistrationGossipValidator;
import tech.pegasys.teku.storage.client.RecentChainData;
import tech.pegasys.teku.storage.server.StateStorageMode;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;

public class GossipRandaoCommitmentRegistrationTestExecutor implements TestExecutor {

  @Override
  public void runTest(final TestDefinition testDefinition) throws Throwable {
    final MetaData metaData = loadYaml(testDefinition, "meta.yaml", MetaData.class);
    final Spec spec = testDefinition.getSpec();
    final BeaconState state =
        loadSsz(
            testDefinition,
            "state.ssz_snappy",
            bytes -> {
              // The fixed-size fork field follows genesis_time, genesis_validators_root and slot.
              final Fork fork = Fork.SSZ_SCHEMA.sszDeserialize(bytes.slice(48, 16));
              final SpecMilestone stateMilestone =
                  SpecMilestone.getPathTo(testDefinition.getMilestone()).stream()
                      .filter(
                          milestone ->
                              spec.getForkSchedule()
                                  .getFork(milestone)
                                  .getCurrentVersion()
                                  .equals(fork.getCurrentVersion()))
                      .findFirst()
                      .orElseThrow(
                          () ->
                              new IllegalArgumentException(
                                  "Unknown state fork version " + fork.getCurrentVersion()));
              return spec.forMilestone(stateMilestone)
                  .getSchemaDefinitions()
                  .getBeaconStateSchema()
                  .sszDeserialize(bytes);
            });
    final RecentChainData recentChainData =
        InMemoryStorageSystemBuilder.create()
            .specProvider(spec)
            .storageMode(StateStorageMode.ARCHIVE)
            .build()
            .recentChainData();
    recentChainData.initializeFromAnchorPoint(createAnchorFromState(spec, state), UInt64.ZERO);
    final RandaoCommitmentRegistrationGossipValidator validator =
        new RandaoCommitmentRegistrationGossipValidator(recentChainData, spec);

    for (final Message message : metaData.messages) {
      final SignedRandaoCommitmentRegistration registration =
          loadSsz(
              testDefinition,
              message.message + ".ssz_snappy",
              SignedRandaoCommitmentRegistration.SSZ_SCHEMA);
      final InternalValidationResult result = safeJoin(validator.validateForGossip(registration));
      GossipTestContext.assertValidationResult(
          "RANDAO commitment registration " + message.message, message.expected, result);
    }
  }

  @SuppressWarnings("unused")
  @JsonIgnoreProperties(ignoreUnknown = true)
  private static class MetaData {
    @JsonProperty(value = "messages", required = true)
    private List<Message> messages;
  }

  @SuppressWarnings("unused")
  @JsonIgnoreProperties(ignoreUnknown = true)
  private static class Message {
    @JsonProperty(value = "message", required = true)
    private String message;

    @JsonProperty(value = "expected", required = true)
    private String expected;
  }
}