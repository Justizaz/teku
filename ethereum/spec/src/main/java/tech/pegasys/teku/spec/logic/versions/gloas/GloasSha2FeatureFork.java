/*
 * Copyright Consensys Software Inc., 2026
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

package tech.pegasys.teku.spec.logic.versions.gloas;

import java.util.Objects;
import org.apache.tuweni.bytes.Bytes;
import org.apache.tuweni.bytes.Bytes32;
import tech.pegasys.teku.infrastructure.crypto.Hash;
import tech.pegasys.teku.spec.SpecMilestone;
import tech.pegasys.teku.spec.config.SpecConfigGloas;

public class GloasSha2FeatureFork {
    private final SpecConfigGloas config;

    public GloasSha2FeatureFork(final SpecConfigGloas config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
    }

    public SpecMilestone getBaseMilestone() {
        return SpecMilestone.GLOAS;
    }

    public SpecConfigGloas getConfig() {
        return config;
    }

    public Bytes32 hash(final Bytes input) {
        return Hash.sha256(Objects.requireNonNull(input, "input must not be null"));
    }
}