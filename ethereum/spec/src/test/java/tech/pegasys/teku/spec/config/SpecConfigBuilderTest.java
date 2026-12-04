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

package tech.pegasys.teku.spec.config;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static tech.pegasys.teku.spec.SpecMilestone.ELECTRA;
import static tech.pegasys.teku.spec.SpecMilestone.FULU;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.apache.tuweni.bytes.Bytes32;
import org.apache.tuweni.units.bigints.UInt256;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.infrastructure.bytes.Bytes4;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.SpecFactory;
import tech.pegasys.teku.spec.SpecMilestone;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.config.builder.AltairBuilder;
import tech.pegasys.teku.spec.config.builder.BellatrixBuilder;
import tech.pegasys.teku.spec.config.builder.CapellaBuilder;
import tech.pegasys.teku.spec.config.builder.DenebBuilder;
import tech.pegasys.teku.spec.config.builder.Eip8321Builder;
import tech.pegasys.teku.spec.config.builder.ElectraBuilder;
import tech.pegasys.teku.spec.config.builder.FuluBuilder;
import tech.pegasys.teku.spec.config.builder.SpecConfigBuilder;
import tech.pegasys.teku.spec.datastructures.util.ForkAndSpecMilestone;
import tech.pegasys.teku.spec.util.DataStructureUtil;

class SpecConfigBuilderTest {

  private final DataStructureUtil dataStructureUtil =
      new DataStructureUtil(TestSpecFactory.createDefault());
  private static final Set<Class<?>> BUILDERS =
      Set.of(
          SpecConfigBuilder.class,
          AltairBuilder.class,
          BellatrixBuilder.class,
          CapellaBuilder.class,
          DenebBuilder.class,
          ElectraBuilder.class,
          Eip8321Builder.class,
          FuluBuilder.class);

  /**
   * Ensures Builders have actually non-primitive setters, because primitive setters are silently
   * filled with 0's and doesn't lead to client startup failure with clear missing field error
   */
  @Test
  public void shouldHaveOnlyNonPrimitiveSetters() {
    for (final Class<?> builderClass : BUILDERS) {
      final Method[] methods = builderClass.getDeclaredMethods();

      for (Method method : methods) {
        final Parameter[] parameters = method.getParameters();
        // Check if method has exactly one parameter, most of these methods are setters, others have
        // non-primitive inputs
        if (parameters.length == 1) {
          final Class<?> paramType = parameters[0].getType();
          assertThat(paramType.isPrimitive())
              .withFailMessage(
                  "Builder [%s] method \"%s(%s)\" has primitive input",
                  builderClass.getSimpleName(), method.getName(), paramType)
              .isFalse();
        }
      }
    }
  }

  /**
   * Ensures Builders have actually non-primitive non-final fields, because primitive fields are
   * silently filled with 0's and doesn't lead to client startup failure with clear missing field
   * error
   */
  @Test
  public void shouldHaveOnlyNonPrimitiveFields() {
    for (final Class<?> builderClass : BUILDERS) {
      Arrays.stream(builderClass.getDeclaredFields())
          .filter(field -> !Modifier.isFinal(field.getModifiers()))
          .forEach(
              field -> {
                final Class<?> fieldType = field.getType();
                assertThat(fieldType.isPrimitive())
                    .withFailMessage(
                        "Builder [%s] field \"%s %s\" has primitive type",
                        builderClass.getSimpleName(), fieldType, field.getName())
                    .isFalse();
              });
    }
  }

  @Test
  public void shouldCreateSpecVersionWithEffectiveSpecConfigVersion() {
    final Spec spec = getSpec(__ -> {});
    spec.getForkSchedule().getActiveMilestones().stream()
        .map(ForkAndSpecMilestone::getSpecMilestone)
        .forEach(
            milestone ->
                assertThat(spec.forMilestone(milestone).getConfig().getMilestone())
                    .isEqualTo(milestone));
  }

  @Test
  @Disabled("There is no non-active config at the moment, revisit this when we add Fulu")
  public void shouldCreateSpecExposingNonActiveConfig() {
    final Spec spec = getSpec(__ -> {});
    assertThat(spec.getForkSchedule().getHighestSupportedMilestone()).isNotEqualTo(ELECTRA);
    assertThat(spec.getSpecConfigAndParent().specConfig().getMilestone()).isEqualTo(FULU);
  }

  @Test
  public void shouldLoadAltairForkEpoch() {
    final UInt64 randomEpoch = dataStructureUtil.randomUInt64(100_000);
    final Spec spec =
        getSpec(
            phase0Builder ->
                phase0Builder.altairForkEpoch(randomEpoch).bellatrixForkEpoch(randomEpoch.plus(1)));

    assertThat(spec.getGenesisSpec().getConfig().getRawConfig().get("ALTAIR_FORK_EPOCH"))
        .isEqualTo(randomEpoch);
  }

  @Test
  public void shouldLoadBellatrixForkEpoch() {
    final UInt64 randomEpoch = dataStructureUtil.randomUInt64(100_000);
    final Spec spec = getSpec(phase0Builder -> phase0Builder.bellatrixForkEpoch(randomEpoch));

    assertThat(spec.getGenesisSpec().getConfig().getRawConfig().get("BELLATRIX_FORK_EPOCH"))
        .isEqualTo(randomEpoch);
  }

  @Test
  public void shouldLoadTerminalTotalDifficulty() {
    final UInt256 randomUInt256 = dataStructureUtil.randomUInt256();
    final Spec spec =
        getSpec(
            phase0Builder ->
                phase0Builder.bellatrixBuilder(
                    mergeBuilder -> mergeBuilder.terminalTotalDifficulty(randomUInt256)));

    assertThat(spec.getGenesisSpec().getConfig().getRawConfig().get("TERMINAL_TOTAL_DIFFICULTY"))
        .isEqualTo(randomUInt256);
  }

  @Test
  public void shouldLoadTerminalBlockHash() {
    final Bytes32 randomBytes32 = dataStructureUtil.randomBytes32();
    final Spec spec =
        getSpec(
            phase0Builder ->
                phase0Builder.bellatrixBuilder(
                    mergeBuilder -> mergeBuilder.terminalBlockHash(randomBytes32)));

    assertThat(spec.getGenesisSpec().getConfig().getRawConfig().get("TERMINAL_BLOCK_HASH"))
        .isEqualTo(randomBytes32);
  }

  @Test
  public void shouldLoadTerminalBlockHashActivationEpoch() {
    final UInt64 randomUInt64 = dataStructureUtil.randomUInt64();
    final Spec spec =
        getSpec(
            phase0Builder ->
                phase0Builder.bellatrixBuilder(
                    mergeBuilder -> mergeBuilder.terminalBlockHashActivationEpoch(randomUInt64)));

    assertThat(
            spec.getGenesisSpec()
                .getConfig()
                .getRawConfig()
                .get("TERMINAL_BLOCK_HASH_ACTIVATION_EPOCH"))
        .isEqualTo(randomUInt64);
  }

  @Test
  public void shouldPublishMinTransactionGasInRawConfig() {
    final UInt64 minTransactionGas = UInt64.valueOf(12_000);
    final Spec spec =
        getSpec(
            phase0Builder ->
                phase0Builder.gloasBuilder(
                    gloasBuilder -> gloasBuilder.minTransactionGas(minTransactionGas)));

    assertThat(spec.getGenesisSpec().getConfig().getRawConfig().get("MIN_TRANSACTION_GAS"))
        .isEqualTo(minTransactionGas);
  }

  @Test
  public void shouldRejectZeroMinTransactionGas() {
    assertThatThrownBy(
            () ->
                getSpec(
                    phase0Builder ->
                        phase0Builder.gloasBuilder(
                            gloasBuilder -> gloasBuilder.minTransactionGas(UInt64.ZERO))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("MIN_TRANSACTION_GAS must be positive");
  }

  @Test
  void shouldBuildEip8321AsDirectGloasSuccessor() {
    final Bytes4 version = Bytes4.fromHexString("0xe8321038");
    final SpecConfigAndParent<? extends SpecConfig> config =
        SpecConfigLoader.loadConfig(
            "minimal",
            builder ->
                builder
                    .eip8321ForkEpoch(UInt64.ONE)
                    .eip8321ForkVersion(version)
                    .eip8321Builder(
                        eip ->
                            eip.commitmentRegistrationDelay(UInt64.valueOf(3))
                                .maxRandaoCommitmentRegistrations(128)));
    final SpecConfigEip8321 eip = SpecConfigEip8321.required(config.specConfig());
    assertThat(eip.getMilestone()).isEqualTo(SpecMilestone.EIP8321);
    assertThat(eip.getEip8321ForkVersion()).isEqualTo(version);
    assertThat(eip.getEip8321ForkEpoch()).isEqualTo(UInt64.ONE);
    assertThat(eip.getCommitmentRegistrationDelay()).isEqualTo(UInt64.valueOf(3));
    assertThat(eip.getMaxRandaoCommitmentRegistrations()).isEqualTo(128);
    assertThat(eip.toVersionHeze()).isEmpty();
    assertThat(config.parentSpecConfig().orElseThrow().specConfig().getMilestone())
        .isEqualTo(SpecMilestone.GLOAS);
    assertThat(eip.getRawConfig().get("EIP8321_FORK_EPOCH")).isEqualTo(UInt64.ONE);
    assertThat(eip.getRawConfig().get("COMMITMENT_REGISTRATION_DELAY"))
        .isEqualTo(UInt64.valueOf(3));
    assertThat(eip.getRawConfig().get("MAX_RANDAO_COMMITMENT_REGISTRATIONS")).isEqualTo(128);
    assertThat(eip.getMinTransactionGas())
        .isEqualTo(
            SpecConfigGloas.required(config.parentSpecConfig().orElseThrow().specConfig())
                .getMinTransactionGas());
  }

  @Test
  void shouldRejectBothSuccessorsIncludingEqualEpochs() {
    for (final UInt64 hezeEpoch : new UInt64[] {UInt64.ONE, UInt64.valueOf(2)}) {
      assertThatThrownBy(
              () ->
                  SpecConfigLoader.loadConfig(
                      "minimal",
                      builder -> builder.hezeForkEpoch(hezeEpoch).eip8321ForkEpoch(UInt64.ONE)))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("Heze and EIP-8321 cannot both be enabled");
    }
  }

  @Test
  void shouldRequireEipParametersAndMinimumDelay() {
    assertThatThrownBy(
            () ->
                SpecConfigLoader.loadConfig(
                    "minimal",
                    builder ->
                        builder
                            .eip8321ForkEpoch(UInt64.ONE)
                            .eip8321ForkVersion(Bytes4.fromHexString("0xe8321038"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("COMMITMENT_REGISTRATION_DELAY");
    assertThatThrownBy(
            () ->
                SpecConfigLoader.loadConfig(
                    "minimal",
                    builder ->
                        builder
                            .eip8321ForkEpoch(UInt64.ONE)
                            .eip8321ForkVersion(Bytes4.fromHexString("0xe8321038"))
                            .eip8321Builder(
                                eip ->
                                    eip.commitmentRegistrationDelay(UInt64.ONE)
                                        .maxRandaoCommitmentRegistrations(128))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("COMMITMENT_REGISTRATION_DELAY must be at least");
  }

  @Test
  void shouldPreserveDisabledAndHezeConfigurations() {
    final SpecConfigAndParent<? extends SpecConfig> config =
        SpecConfigLoader.loadConfig("minimal", builder -> {});
    assertThat(config.specConfig().getEip8321ForkEpoch()).isEqualTo(SpecConfig.FAR_FUTURE_EPOCH);
    assertThat(config.specConfig().toVersionHeze()).isPresent();
    assertThat(config.specConfig().toVersionEip8321()).isEmpty();
    assertThat(config.parentSpecConfig().orElseThrow().specConfig().getMilestone())
        .isEqualTo(SpecMilestone.GLOAS);
    final SpecConfigAndParent<? extends SpecConfig> heze =
        SpecConfigLoader.loadConfig("minimal", builder -> builder.hezeForkEpoch(UInt64.ONE));
    assertThat(heze.specConfig().getHezeForkEpoch()).isEqualTo(UInt64.ONE);
    assertThat(heze.specConfig().toVersionHeze()).isPresent();
    assertThat(heze.specConfig().toVersionEip8321()).isEmpty();
  }

  @Test
  void shouldRequireVersionWhenEipEnabled() {
    assertThatThrownBy(
            () ->
                SpecConfigLoader.loadConfig(
                    "minimal", builder -> builder.eip8321ForkEpoch(UInt64.ONE)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("EIP8321_FORK_VERSION");
  }

  @Test
  void shouldReadEipConfigurationOverrides() {
    final SpecConfigAndParent<? extends SpecConfig> config =
        SpecConfigLoader.loadConfig(
            "minimal",
            builder -> {},
            Map.of(
                "EIP8321_FORK_EPOCH", "1",
                "EIP8321_FORK_VERSION", "0xe8321038",
                "COMMITMENT_REGISTRATION_DELAY", "3",
                "MAX_RANDAO_COMMITMENT_REGISTRATIONS", "128"));
    final SpecConfigEip8321 eip = SpecConfigEip8321.required(config.specConfig());
    assertThat(eip.getEip8321ForkVersion()).isEqualTo(Bytes4.fromHexString("0xe8321038"));
    assertThat(eip.getEip8321ForkEpoch()).isEqualTo(UInt64.ONE);
    assertThat(eip.getCommitmentRegistrationDelay()).isEqualTo(UInt64.valueOf(3));
    assertThat(eip.getMaxRandaoCommitmentRegistrations()).isEqualTo(128);
  }

  @Test
  void shouldDefaultDisabledEipValuesToZero() {
    final Eip8321Builder builder = new Eip8321Builder();
    builder.validate();
    assertThat(builder.getValidationMap().get("commitmentRegistrationDelay"))
        .isEqualTo(UInt64.ZERO);
    assertThat(builder.getValidationMap().get("maxRandaoCommitmentRegistrations")).isEqualTo(0);
  }

  @Test
  void shouldPublishProgrammaticEipOverridesInsteadOfRawValues() {
    final SpecConfigAndParent<? extends SpecConfig> config =
        SpecConfigLoader.loadConfig(
            "minimal",
            builder ->
                builder
                    .rawConfig(
                        Map.of(
                            "COMMITMENT_REGISTRATION_DELAY", "3",
                            "MAX_RANDAO_COMMITMENT_REGISTRATIONS", "128"))
                    .eip8321ForkEpoch(UInt64.ONE)
                    .eip8321ForkVersion(Bytes4.fromHexString("0xe8321038"))
                    .eip8321Builder(
                        eip ->
                            eip.commitmentRegistrationDelay(UInt64.valueOf(4))
                                .maxRandaoCommitmentRegistrations(64)));
    final SpecConfigEip8321 eip = SpecConfigEip8321.required(config.specConfig());
    assertThat(eip.getCommitmentRegistrationDelay()).isEqualTo(UInt64.valueOf(4));
    assertThat(eip.getMaxRandaoCommitmentRegistrations()).isEqualTo(64);
    assertThat(eip.getRawConfig().get("COMMITMENT_REGISTRATION_DELAY"))
        .isEqualTo(UInt64.valueOf(4));
    assertThat(eip.getRawConfig().get("MAX_RANDAO_COMMITMENT_REGISTRATIONS")).isEqualTo(64);
  }

  @Test
  void shouldRejectNegativeRegistrationMaximum() {
    assertThatThrownBy(
            () ->
                SpecConfigLoader.loadConfig(
                    "minimal",
                    builder ->
                        builder
                            .eip8321ForkEpoch(UInt64.ONE)
                            .eip8321ForkVersion(Bytes4.fromHexString("0xe8321038"))
                            .eip8321Builder(
                                eip ->
                                    eip.commitmentRegistrationDelay(UInt64.valueOf(3))
                                        .maxRandaoCommitmentRegistrations(-1))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("MAX_RANDAO_COMMITMENT_REGISTRATIONS");
  }

  private Spec getSpec(final Consumer<SpecConfigBuilder> consumer) {
    final SpecConfigAndParent<? extends SpecConfig> config =
        SpecConfigLoader.loadConfig("mainnet", consumer);
    return SpecFactory.create(config);
  }
}
