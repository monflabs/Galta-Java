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

import java.util.List;

import org.monflabs.js.debugger.ui.model.PropertyEntry;
import org.monflabs.js.debugger.ui.model.RemoteValue;

import junit.framework.TestCase;

/** A refresh is merged into the tree: what was open stays open, and the rows keep their node. */
public class PropertyTreeTest extends TestCase {

	private static RemoteValue object(final String id) {
		return new RemoteValue("object", null, "Object", "Object", null, null, id);
	}

	private static RemoteValue number(final int n) {
		return new RemoteValue("number", null, null, String.valueOf(n), n, null, null);
	}

	private static PropertyEntry entry(final String name, final RemoteValue value) {
		return new PropertyEntry(name, value, true, true, false);
	}

	// "obj-N" holds a = N and inner, "inner-N" holds x = N: a new pause, a new N
	private static PropertyTree tree() {
		return new PropertyTree((objectId, whenReady) -> {
			final String n = objectId.substring(objectId.indexOf('-') + 1);
			whenReady.accept(objectId.startsWith("obj-")
					? List.of(entry("a", number(Integer.parseInt(n))), entry("inner", object("inner-" + n)))
					: List.of(entry("x", number(Integer.parseInt(n)))));
		});
	}

	private static void pause(final PropertyTree tree, final int n) {
		tree.setRows(List.of(new PropertyTree.Row("obj", "obj: Object", object("obj-" + n))));
	}

	public void testAnOpenedObjectStaysOpenedWithItsNewValues() {
		final PropertyTree tree = tree();
		pause(tree, 1);
		tree.tree.expandRow(0);
		tree.tree.expandRow(2); // inner
		assertEquals(List.of("obj: Object", "a: 1", "inner: Object", "x: 1"), tree.rows());
		final Object node = tree.tree.getPathForRow(0).getLastPathComponent();
		pause(tree, 2);
		assertEquals(List.of("obj: Object", "a: 2", "inner: Object", "x: 2"), tree.rows());
		// the same node, updated in place: nothing was rebuilt
		assertTrue(tree.tree.getPathForRow(0).getLastPathComponent() == node);
	}

	public void testAClosedObjectStaysClosed() {
		final PropertyTree tree = tree();
		pause(tree, 1);
		tree.tree.expandRow(0);
		tree.tree.collapseRow(0);
		pause(tree, 2);
		assertEquals(List.of("obj: Object"), tree.rows());
		tree.tree.expandRow(0);
		assertEquals(List.of("obj: Object", "a: 2", "inner: Object"), tree.rows());
	}

	public void testARowThatComesBackOpensAsItWas() {
		final PropertyTree tree = tree();
		pause(tree, 1);
		tree.tree.expandRow(0);
		tree.setRows(List.of());
		assertEquals(List.of(), tree.rows());
		pause(tree, 3);
		assertEquals(List.of("obj: Object", "a: 3", "inner: Object"), tree.rows());
	}

	public void testAStaleTreeKeepsItsRows() {
		final PropertyTree tree = tree();
		pause(tree, 1);
		tree.tree.expandRow(0);
		tree.setStale(true);
		assertEquals(false, tree.tree.isEnabled());
		assertEquals(List.of("obj: Object", "a: 1", "inner: Object"), tree.rows());
		tree.setStale(false);
		pause(tree, 2);
		assertEquals(List.of("obj: Object", "a: 2", "inner: Object"), tree.rows());
	}

	public void testARowOpenedTheFirstTimeStaysClosedOnceTheUserClosedIt() {
		final PropertyTree tree = tree();
		pause(tree, 1);
		tree.openFirstTime("obj");
		assertEquals(List.of("obj: Object", "a: 1", "inner: Object"), tree.rows());
		tree.tree.collapseRow(0);
		pause(tree, 2);
		tree.openFirstTime("obj");
		assertEquals(List.of("obj: Object"), tree.rows());
	}

	public void testRowsAreAddedRemovedAndReorderedByKey() {
		final PropertyTree tree = tree();
		tree.setRows(List.of(new PropertyTree.Row("a", "a: 1", number(1)), new PropertyTree.Row("b", "b: 2", number(2))));
		final Object b = tree.tree.getPathForRow(1).getLastPathComponent();
		tree.setRows(List.of(new PropertyTree.Row("c", "c: 3", number(3)), new PropertyTree.Row("b", "b: 2", number(2))));
		assertEquals(List.of("c: 3", "b: 2"), tree.rows());
		assertTrue(tree.tree.getPathForRow(1).getLastPathComponent() == b);
	}
}
