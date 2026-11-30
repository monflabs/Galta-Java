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

package org.monflabs.js.debugger.ui.panel;

import java.util.ArrayList;
import java.util.List;

import org.monflabs.js.debugger.ui.model.CallFrame;
import org.monflabs.js.debugger.ui.model.PropertyEntry;
import org.monflabs.js.debugger.ui.model.RemoteValue;
import org.monflabs.js.debugger.ui.model.Scope;

import junit.framework.TestCase;

/** The innermost scope of a paused frame is shown opened, as in Chrome; the global one is not. */
public class ScopesPanelTest extends TestCase {

	private static RemoteValue object(final String id) {
		return new RemoteValue("object", null, "Object", "Object", null, null, id);
	}

	private static PropertyEntry number(final String name, final int value) {
		return new PropertyEntry(name, new RemoteValue("number", null, null, String.valueOf(value), value, null, null),
				true, true, false);
	}

	private final List<String> fetched = new ArrayList<>();
	private final ScopesPanel panel = new ScopesPanel((objectId, whenReady) -> {
		fetched.add(objectId);
		if (objectId.startsWith("local-")) {
			// a step: local-N holds o, an object o-N holding v = N
			whenReady.accept(List.of(new PropertyEntry("o", object("o-" + objectId.substring(6)), true, true, false)));
			return;
		}
		if (objectId.startsWith("o-")) {
			whenReady.accept(List.of(number("v", Integer.parseInt(objectId.substring(2)))));
			return;
		}
		whenReady.accept("script".equals(objectId) ? List.of(number("top", 2), number("c", 3)) : List.of(number("x", 1)));
	});

	private static CallFrame frame(final Scope... scopes) {
		return new CallFrame("0", "", "file:///a.js", "1", 0, 0, List.of(scopes), null);
	}

	public void testTheInnermostScopeIsOpened() {
		panel.setFrame(frame(new Scope("script", null, object("script")), new Scope("global", "global", object("global"))));
		assertEquals(List.of("script"), fetched);
		assertEquals(List.of("Script", "top: 2", "c: 3", "Global: global"), panel.rows());
	}

	public void testAFrameWithOnlyTheGlobalScopeOpensNothing() {
		panel.setFrame(frame(new Scope("global", "global", object("global"))));
		assertEquals(List.of(), fetched);
		assertEquals(List.of("Global: global"), panel.rows());
	}

	public void testAStepKeepsWhatWasOpen() {
		panel.setFrame(frame(new Scope("local", "f", object("local-1"))));
		assertEquals(List.of("Local: f", "o: Object"), panel.rows());
		panel.expandRow(1);
		assertEquals(List.of("Local: f", "o: Object", "v: 1"), panel.rows());
		// resume: kept, greyed; the next pause is merged in
		panel.clear();
		assertFalse(panel.isCurrent());
		assertEquals(List.of("Local: f", "o: Object", "v: 1"), panel.rows());
		panel.setFrame(frame(new Scope("local", "f", object("local-2"))));
		assertTrue(panel.isCurrent());
		assertEquals(List.of("Local: f", "o: Object", "v: 2"), panel.rows());
	}

	public void testDetachingEmptiesThePane() {
		panel.setFrame(frame(new Scope("local", "f", object("local-1"))));
		panel.clear();
		panel.reset();
		assertEquals(List.of(), panel.rows());
		assertTrue(panel.isCurrent());
	}
}
