package io.quarkiverse.mutationtesting.deployment;

import java.util.function.Consumer;
import java.util.function.Predicate;

import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.Declaration;
import org.jboss.jandex.DotName;
import org.jboss.jandex.MethodInfo;
import org.jboss.logging.Logger;

import io.quarkiverse.mutationtesting.runtime.MutationTestingBuildTimeConfig;
import io.quarkiverse.mutationtesting.runtime.RequestTargetProbe;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.AnnotationsTransformerBuildItem;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.IsTest;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.resteasy.reactive.spi.ContainerResponseFilterBuildItem;

class MutationTestingProcessor {

    private static final Logger LOG = Logger.getLogger(MutationTestingProcessor.class);

    private static final String FEATURE = "mutation-testing";
    private static final String SWITCHABLE_SECURITY_CHECK_STORAGE = "io.quarkiverse.mutationtesting.runtime.SwitchableSecurityCheckStorage";
    private static final String SWITCHABLE_VALIDATOR = "io.quarkiverse.mutationtesting.runtime.SwitchableValidator";
    private static final String RUNTIME_PACKAGE = "io.quarkiverse.mutationtesting.runtime.";
    private static final DotName SWITCHABLE_TRANSACTIONAL = DotName.createSimple(RUNTIME_PACKAGE + "SwitchableTransactional");
    private static final DotName TRANSACTIONAL = DotName.createSimple("jakarta.transaction.Transactional");

    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep(onlyIf = IsTest.class)
    void reportRequestTargetsToTestTracing(Capabilities capabilities,
            BuildProducer<ContainerResponseFilterBuildItem> responseFilters) {
        if (capabilities.isPresent(Capability.REST)) {
            responseFilters.produce(new ContainerResponseFilterBuildItem.Builder(RequestTargetProbe.class.getName()).build());
        }
    }

    @BuildStep(onlyIf = IsTest.class)
    void makeSecurityChecksSwitchable(Capabilities capabilities, BuildProducer<AdditionalBeanBuildItem> additionalBeans) {
        if (capabilities.isPresent(Capability.SECURITY)) {
            additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                    .addBeanClass(SWITCHABLE_SECURITY_CHECK_STORAGE).build());
        }
    }

    @BuildStep(onlyIf = IsTest.class)
    void makeValidationSwitchable(Capabilities capabilities, BuildProducer<AdditionalBeanBuildItem> additionalBeans) {
        if (capabilities.isPresent(Capability.HIBERNATE_VALIDATOR)) {
            additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                    .addBeanClass(SWITCHABLE_VALIDATOR).build());
        }
    }

    @BuildStep(onlyIf = IsTest.class)
    void makeTransactionsSwitchable(Capabilities capabilities, BuildProducer<AdditionalBeanBuildItem> additionalBeans,
            BuildProducer<AnnotationsTransformerBuildItem> transformers) {
        if (!capabilities.isPresent(Capability.TRANSACTIONS)) {
            return;
        }
        additionalBeans.produce(AdditionalBeanBuildItem.builder().setUnremovable()
                .addBeanClasses(SWITCHABLE_TRANSACTIONAL.toString(),
                        RUNTIME_PACKAGE + "SwitchableTransactionOuterInterceptor",
                        RUNTIME_PACKAGE + "SwitchableTransactionInnerInterceptor")
                .build());
        transformers.produce(new AnnotationsTransformerBuildItem(
                AnnotationTransformation.forMethods()
                        .whenMethod(new Predicate<MethodInfo>() {
                            @Override
                            public boolean test(MethodInfo method) {
                                return method.hasDeclaredAnnotation(TRANSACTIONAL);
                            }
                        })
                        .transform(new Consumer<AnnotationTransformation.TransformationContext>() {
                            @Override
                            public void accept(AnnotationTransformation.TransformationContext context) {
                                context.add(AnnotationInstance.builder(SWITCHABLE_TRANSACTIONAL).build());
                            }
                        })));
    }

    @BuildStep
    void applyAnnotationMutant(MutationTestingBuildTimeConfig config,
            BuildProducer<AnnotationsTransformerBuildItem> transformers) {
        if (config.annotationMutant().isEmpty()) {
            return;
        }
        String spec = config.annotationMutant().get();
        int hash = spec.indexOf('#');
        int colon = spec.indexOf(':', hash + 1);
        if (hash < 0 || colon < 0) {
            throw new IllegalArgumentException("quarkus.mutation-testing.annotation-mutant must be written as "
                    + "<class>#<method>:<annotation>, but was: " + spec);
        }
        DotName className = DotName.createSimple(spec.substring(0, hash));
        String methodName = spec.substring(hash + 1, colon);
        DotName annotationName = DotName.createSimple(spec.substring(colon + 1));
        LOG.infof("Applying annotation mutant: removing @%s from %s#%s", annotationName, className, methodName);

        transformers.produce(new AnnotationsTransformerBuildItem(
                AnnotationTransformation.builder()
                        .whenDeclaration(new Predicate<Declaration>() {
                            @Override
                            public boolean test(Declaration declaration) {
                                MethodInfo method;
                                if (declaration.kind() == AnnotationTarget.Kind.METHOD) {
                                    method = declaration.asMethod();
                                } else if (declaration.kind() == AnnotationTarget.Kind.METHOD_PARAMETER) {
                                    method = declaration.asMethodParameter().method();
                                } else {
                                    return false;
                                }
                                return method.declaringClass().name().equals(className)
                                        && method.name().equals(methodName);
                            }
                        })
                        .transform(new Consumer<AnnotationTransformation.TransformationContext>() {
                            @Override
                            public void accept(AnnotationTransformation.TransformationContext context) {
                                context.remove(annotation -> annotation.name().equals(annotationName));
                            }
                        })));
    }
}
