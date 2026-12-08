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

package tech.pegasys.teku.statetransition.validation;

import static tech.pegasys.teku.statetransition.validation.InternalValidationResult.ACCEPT;
import static tech.pegasys.teku.statetransition.validation.InternalValidationResult.ignore;
import static tech.pegasys.teku.statetransition.validation.InternalValidationResult.reject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import tech.pegasys.teku.bls.BLSSignatureVerifier;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.BeaconStateEip8321;
import tech.pegasys.teku.spec.signatures.SigningRootUtil;
import tech.pegasys.teku.storage.client.RecentChainData;

/**
 * Validates registrations against the best state. The bounded seen cache is not a pool: eviction or
 * a reorg can cause a previously accepted registration to be accepted again or suppressed until
 * eviction. A pool must independently reconcile its contents against the current chain.
 */
public class RandaoCommitmentRegistrationGossipValidator {
  private static final int MAX_SEEN = 16_384;
  private final RecentChainData recentChainData;
  private final SigningRootUtil signingRootUtil;
  private final int maxSeen;
  private final Map<UInt64, Boolean> seen = new LinkedHashMap<>(16, 0.75f, true);

  public RandaoCommitmentRegistrationGossipValidator(
      final RecentChainData recentChainData, final Spec spec) {
    this(recentChainData, spec, MAX_SEEN);
  }

  RandaoCommitmentRegistrationGossipValidator(
      final RecentChainData recentChainData, final Spec spec, final int maxSeen) {
    this.recentChainData = recentChainData;
    this.signingRootUtil = new SigningRootUtil(spec);
    this.maxSeen = maxSeen;
  }

  public SafeFuture<InternalValidationResult> validateForGossip(
      final SignedRandaoCommitmentRegistration signedRegistration) {
    return recentChainData
        .getBestState()
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Unable to get best state for RANDAO commitment registration processing."))
        .thenApply(state -> validate(state, signedRegistration));
  }

  InternalValidationResult validate(
      final BeaconState state, final SignedRandaoCommitmentRegistration signedRegistration) {
    final Optional<BeaconStateEip8321> maybeState = state.toVersionEip8321();
    if (maybeState.isEmpty()) {
      return ignore("Pre-EIP-8321 state");
    }
    final BeaconStateEip8321 eipState = maybeState.orElseThrow();
    final RandaoCommitmentRegistration registration = signedRegistration.getMessage();
    final UInt64 index = registration.getValidatorIndex();
    if (registration.getCommitment().isZero()) {
      return reject("Zero commitment");
    }
    if (!index.isLessThan(state.getValidators().size())) {
      return reject("Unknown validator %s", index);
    }
    synchronized (seen) {
      if (seen.get(index) != null) {
        return ignore("Already seen validator %s", index);
      }
    }
    if (eipState.getPendingRandaoCommitments().stream()
        .anyMatch(pending -> pending.getValidatorIndex().equals(index))) {
      return ignore("Pending registration for validator %s", index);
    }
    if (!eipState.getRandaoCommitments().get(index.intValue()).get().isZero()) {
      return reject("Already registered validator %s", index);
    }
    if (!BLSSignatureVerifier.SIMPLE.verify(
        state.getValidators().get(index.intValue()).getPublicKey(),
        signingRootUtil.signingRootForRandaoCommitmentRegistration(
            registration, state.getGenesisValidatorsRoot()),
        signedRegistration.getSignature())) {
      return reject("Invalid signature for validator %s", index);
    }
    synchronized (seen) {
      if (seen.get(index) != null) {
        return ignore("Already seen validator %s", index);
      }
      seen.put(index, Boolean.TRUE);
      if (seen.size() > maxSeen) {
        seen.remove(seen.keySet().iterator().next());
      }
    }
    return ACCEPT;
  }
}
