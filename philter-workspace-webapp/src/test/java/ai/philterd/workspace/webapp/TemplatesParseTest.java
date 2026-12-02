/*
 * Copyright 2026 Philterd, LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package ai.philterd.workspace.webapp;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.context.IExpressionContext;
import org.thymeleaf.linkbuilder.StandardLinkBuilder;
import org.thymeleaf.standard.expression.Fragment;
import org.thymeleaf.standard.StandardDialect;
import org.thymeleaf.standard.expression.IStandardVariableExpression;
import org.thymeleaf.standard.expression.IStandardVariableExpressionEvaluator;
import org.thymeleaf.standard.expression.StandardExpressionExecutionContext;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Processes every template, so a template Thymeleaf cannot parse fails the build rather than the page (#95). The
 * case that prompted it: a JavaScript array of arrays, {@code [['a', 'b'], ['c', 'd']]}, in a script without
 * {@code th:inline}, which Thymeleaf reads as an inlined expression.
 *
 * <p>Pages need their controllers' model to render, so every {@code ${...}} and {@code *{...}} here evaluates to
 * null, except a variable a template inserts as a fragment ({@code th:replace="${name}"}), which is the empty
 * fragment. What is checked is that each template, its fragments, and every inlined expression parse and process; what
 * a page shows for real data is left to the page tests.
 */
class TemplatesParseTest {

    private static final Path TEMPLATES = Paths.get("src/main/resources/templates");

    /** A fragment passed in as a variable and inserted with {@code th:replace} or {@code th:insert}. */
    private static final Pattern FRAGMENT_VARIABLE =
            Pattern.compile("th:(?:replace|insert)=\"\\$\\{\\s*(\\w+)\\s*}\"");

    /** Every expression is null, or the empty fragment for a fragment variable: the model is not under test. */
    private static final class NullEvaluator implements IStandardVariableExpressionEvaluator {
        private final Set<String> fragmentVariables;

        NullEvaluator(final Set<String> fragmentVariables) {
            this.fragmentVariables = fragmentVariables;
        }

        @Override
        public Object evaluate(final IExpressionContext context, final IStandardVariableExpression expression,
                               final StandardExpressionExecutionContext expContext) {
            return fragmentVariables.contains(expression.getExpression().trim()) ? Fragment.EMPTY_FRAGMENT : null;
        }
    }

    private static Set<String> fragmentVariables() throws IOException {
        final Set<String> names = new HashSet<>();
        try (Stream<Path> files = Files.walk(TEMPLATES)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".html")).toList()) {
                final Matcher m = FRAGMENT_VARIABLE.matcher(Files.readString(p));
                while (m.find()) names.add(m.group(1));
            }
        }
        return names;
    }

    /** Context-relative links ("/queue") need a web context; here they are left as written. */
    private static final class PlainLinkBuilder extends StandardLinkBuilder {
        @Override
        protected String computeContextPath(final IExpressionContext context, final String base,
                                            final Map<String, Object> parameters) {
            return "";
        }
    }

    private static TemplateEngine engine() throws IOException {
        final FileTemplateResolver resolver = new FileTemplateResolver();
        resolver.setPrefix(TEMPLATES.toAbsolutePath() + "/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        resolver.setCacheable(false);
        final StandardDialect dialect = new StandardDialect();
        dialect.setVariableExpressionEvaluator(new NullEvaluator(fragmentVariables()));
        final TemplateEngine engine = new TemplateEngine();
        engine.setDialect(dialect);
        engine.setLinkBuilder(new PlainLinkBuilder());
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private static List<String> templateNames() throws IOException {
        try (Stream<Path> files = Files.walk(TEMPLATES)) {
            return files.filter(p -> p.toString().endsWith(".html"))
                    .map(p -> TEMPLATES.relativize(p).toString().replace('\\', '/'))
                    .map(n -> n.substring(0, n.length() - ".html".length()))
                    .sorted()
                    .toList();
        }
    }

    /** "[[" or "[(" not followed by an expression: Thymeleaf would still try to parse it as one. */
    private static final Pattern NOT_AN_EXPRESSION = Pattern.compile("\\[[\\[(](?!\\s*[$*#@~]\\{)");

    /**
     * Content under a false {@code th:if} is never processed, so the processing test cannot see it. Every "[[" and "[("
     * in a template, processed or not, must open an inlined expression; a JavaScript array of arrays is written
     * {@code [ [...], [...] ]}.
     */
    @Test
    void noTemplateHasADoubleBracketThatIsNotAnExpression() throws IOException {
        final List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(TEMPLATES)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".html")).sorted().toList()) {
                final List<String> lines = Files.readAllLines(p);
                for (int i = 0; i < lines.size(); i++) {
                    if (NOT_AN_EXPRESSION.matcher(lines.get(i)).find()) {
                        found.add(TEMPLATES.relativize(p) + ":" + (i + 1) + ": " + lines.get(i).trim());
                    }
                }
            }
        }
        assertTrue(found.isEmpty(), String.join("\n", found));
    }

    @TestFactory
    Stream<DynamicTest> everyTemplateProcesses() throws IOException {
        final List<String> names = templateNames();
        assertFalse(names.isEmpty(), "no templates found under " + TEMPLATES.toAbsolutePath());
        final TemplateEngine engine = engine();
        return names.stream().map(name -> DynamicTest.dynamicTest(name,
                () -> assertDoesNotThrow(() -> engine.process(name, new Context()), name)));
    }
}
