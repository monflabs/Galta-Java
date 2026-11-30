/*
 * Copyright (c) 2019-2026 Philippe Riand
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package tests.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.monflabs.galtajs.JSEnvironment;
import org.monflabs.galtajs.debug.api.BreakpointRequest;
import org.monflabs.galtajs.debug.api.DebugFrame;
import org.monflabs.galtajs.debug.api.DebugListener;
import org.monflabs.galtajs.debug.api.DebugProperty;
import org.monflabs.galtajs.debug.api.DebugScope;
import org.monflabs.galtajs.debug.api.DebugScope.ScopeType;
import org.monflabs.galtajs.debug.api.DebugScript;
import org.monflabs.galtajs.debug.api.PauseReason;
import org.monflabs.galtajs.debug.api.PausedEvent;
import org.monflabs.galtajs.debug.api.impl.DebuggerImpl;
import org.monflabs.galtajs.environments.JavaScriptEnvironment;
import org.monflabs.galtajs.modules.JSInterpretedUnit;
import org.monflabs.galtajs.modules.JSMemoryModuleResolver;
import org.monflabs.galtajs.rt.interpreter.InterpretedGlobalRuntimeContext;

import junit.framework.TestCase;

/**
 * The debugger on a module graph: every imported module is a script of its
 * own, with its own url, breakpoints and frames, and stepping walks the
 * module bodies in evaluation order. Also the scopes a paused frame lists.
 */
public class DebuggerModulesTest extends TestCase {

	private static final String COUNTER = """
			// counter.js
			export let count = 0;

			export function increment() {
			    count += 1;
			}

			export default 'the counter module';

			var secret = 'module scoped';
			""";

	private static final String APP = """
			// app.js
			import theDefault, { count, increment } from './counter.js';
			import * as counter from './counter.js';

			increment();

			export { count };
			export const first = theDefault;
			export function bump() { increment(); }
			export const viaNamespace = counter.count;
			""";

	private static final String MAIN = """
			import { count, first, bump, viaNamespace } from './app.js';
			import theDefault, { count as direct, increment } from './counter.js';

			var out = [];
			out.push(theDefault);
			out.push(count, direct);
			bump();
			increment();
			out.push(count);
			const local = first;
			export { count, local };
			""";

	private DebuggerImpl debugger;
	private final List<DebugScript> announced = new ArrayList<>();
	private final BlockingQueue<PausedEvent> pauses = new LinkedBlockingQueue<>();
	private final CountDownLatch finished = new CountDownLatch(1);

	@Override
	protected void tearDown() {
		if (debugger != null) {
			debugger.close();
		}
	}

	private void openSample() {
		JSMemoryModuleResolver resolver = new JSMemoryModuleResolver();
		resolver.put("counter.js", COUNTER).put("./counter.js", COUNTER);
		resolver.put("app.js", APP).put("./app.js", APP);
		JSEnvironment env = JavaScriptEnvironment.newBuilder().debug(true).addModuleResolver(resolver).build();
		open(env, env.createScript(MAIN, "main.js", JSEnvironment.SCRIPT_MODULE));
	}

	private void openScript(String source) {
		JSEnvironment env = JavaScriptEnvironment.newBuilder().debug(true).build();
		open(env, env.createScript(source, "main.js"));
	}

	private void open(JSEnvironment env, JSInterpretedUnit unit) {
		debugger = new DebuggerImpl(unit, () -> new InterpretedGlobalRuntimeContext(env, env.createProgramExecutor()));
		debugger.addListener(new DebugListener() {
			@Override
			public void scriptParsed(DebugScript script) {
				announced.add(script);
			}
			@Override
			public void paused(PausedEvent event) {
				pauses.add(event);
			}
			@Override
			public void executionFinished() {
				finished.countDown();
			}
		});
	}

	// Runs to the end, handing every pause to `action` (which resumes it
	// somehow), and returns the pauses as url:line
	private List<String> runToEnd(Consumer<PausedEvent> action) throws Exception {
		List<String> stops = new ArrayList<>();
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
		while (System.nanoTime() < deadline) {
			PausedEvent event = pauses.poll(50, TimeUnit.MILLISECONDS);
			if (event != null) {
				stops.add(where(event.frames().get(0)));
				action.accept(event);
			} else if (finished.getCount() == 0) {
				return stops;
			}
		}
		throw new AssertionError("the script did not finish, stopped at " + stops);
	}

	private static String where(DebugFrame frame) {
		return frame.location().script().url() + ":" + frame.location().line();
	}

	private static List<String> urls(List<DebugScript> scripts) {
		return scripts.stream().map(DebugScript::url).toList();
	}

	public void testStepOverWalksTheModulesInEvaluationOrder() throws Exception {
		openSample();
		debugger.pauseOnStart();
		debugger.start();
		List<String> stops = runToEnd(PausedEvent::stepOver);
		// No stop on an import, an export list, or a function declaration
		assertEquals(List.of("counter.js:2", "counter.js:8", "counter.js:10",
				"app.js:5", "app.js:8", "app.js:10",
				"main.js:4", "main.js:5", "main.js:6", "main.js:7", "main.js:8", "main.js:9", "main.js:10"), stops);
		assertEquals(List.of("main.js", "counter.js", "app.js"), urls(announced));
		assertEquals(announced, debugger.scripts());
		for (DebugScript script : announced) {
			assertTrue(script.url(), script.isModule());
		}
		assertTrue(announced.get(1).source().contains("export let count = 0;"));
	}

	public void testBreakpointsInImportedModulesHit() throws Exception {
		openSample();
		// "count += 1;", reached from app.js, then twice from main.js
		debugger.setBreakpoint(BreakpointRequest.at("counter.js", 5));
		debugger.setBreakpoint(BreakpointRequest.at("app.js", 8));
		debugger.start();
		List<List<String>> stacks = new ArrayList<>();
		List<String> stops = runToEnd(event -> {
			assertEquals(PauseReason.BREAKPOINT, event.reason());
			stacks.add(event.frames().stream().map(DebuggerModulesTest::where).toList());
			event.resume();
		});
		assertEquals(List.of("counter.js:5", "app.js:8", "counter.js:5", "counter.js:5"), stops);
		assertEquals(List.of("counter.js:5", "app.js:5"), stacks.get(0));
		assertEquals(List.of("counter.js:5", "app.js:9", "main.js:7"), stacks.get(2));
		assertEquals(List.of("counter.js:5", "main.js:8"), stacks.get(3));
	}

	public void testABreakpointOnTheRootScriptDoesNotHitAModuleOnTheSameLine() throws Exception {
		openSample();
		// counter.js:2 is a statement; main.js:2 is an import
		debugger.setBreakpoint(BreakpointRequest.at("main.js", 2));
		debugger.start();
		assertEquals(List.of(), runToEnd(PausedEvent::resume));
	}

	public void testStepOverSkipsFunctionDeclarationsInAScript() throws Exception {
		openScript("""
				var a = 1;
				function f() { return 2; }
				let b = f();
				class K {}
				""");
		debugger.pauseOnStart();
		debugger.start();
		assertEquals(List.of("main.js:1", "main.js:3", "main.js:4"), runToEnd(PausedEvent::stepOver));
	}

	// The outer function returned before inner runs: its scope still shows
	// both its parameter and its variable
	public void testScopesOfAClosureAndOfAScript() throws Exception {
		openScript("""
				let top = 1; const k = 2;
				function outer(a) { var o = a; return function inner(b) { var i = b + o; debugger; }; }
				outer(1)(2);
				""");
		debugger.start();
		List<List<String>> scopes = new ArrayList<>();
		runToEnd(event -> {
			scopes.addAll(describeScopes(event));
			event.resume();
		});
		assertEquals(List.of(
				List.of("LOCAL inner", "b", "i", "inner"),
				List.of("CLOSURE outer", "a", "o"),
				List.of("SCRIPT", "top", "k"),
				List.of("GLOBAL")), scopes);
	}

	public void testScopesOfAModuleFrame() throws Exception {
		openSample();
		debugger.setBreakpoint(BreakpointRequest.at("counter.js", 5));
		debugger.setBreakpoint(BreakpointRequest.at("app.js", 10));
		debugger.setBreakpoint(BreakpointRequest.at("main.js", 10));
		debugger.start();
		List<List<List<String>>> pausesScopes = new ArrayList<>();
		runToEnd(event -> {
			pausesScopes.add(describeScopes(event));
			event.resume();
		});
		// increment() called from app.js: no unused `arguments`, the module's
		// own declarations, then the global scope the module resolves names in
		assertEquals(List.of(
				List.of("LOCAL increment"),
				List.of("MODULE", "count", "increment", "secret"),
				List.of("GLOBAL")), pausesScopes.get(0));
		List<List<String>> app = pausesScopes.get(1);
		assertEquals("MODULE", app.get(0).get(0));
		assertEquals(List.of("bump", "count", "counter", "first", "increment", "theDefault", "viaNamespace"),
				app.get(0).subList(1, app.get(0).size()).stream().sorted().toList());
		List<List<String>> main = pausesScopes.get(4);
		assertEquals("MODULE", main.get(0).get(0));
		assertTrue(main.get(0).toString(), main.get(0).containsAll(List.of("bump", "count", "direct", "first", "increment", "local", "out", "theDefault", "viaNamespace")));
	}

	// Each scope as its type (and name), then its variables; the global
	// object's own properties are left out
	private List<List<String>> describeScopes(PausedEvent event) {
		try {
			return event.call(() -> {
				List<List<String>> result = new ArrayList<>();
				for (DebugScope scope : event.frames().get(0).scopes()) {
					List<String> entry = new ArrayList<>();
					entry.add(scope.name() != null ? scope.type() + " " + scope.name() : scope.type().name());
					if (scope.type() != ScopeType.GLOBAL) {
						for (DebugProperty p : debugger.values().ownProperties(scope.object(), true, false)) {
							entry.add(p.name());
						}
					}
					result.add(entry);
				}
				return result;
			});
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}
}
