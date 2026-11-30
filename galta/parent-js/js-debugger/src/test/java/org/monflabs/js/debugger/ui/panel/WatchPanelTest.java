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

import java.awt.Component;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTree;

import org.monflabs.js.debugger.ui.model.PropertyEntry;
import org.monflabs.js.debugger.ui.model.RemoteValue;

import junit.framework.TestCase;

/** A right-click on the Watch pane opens a menu; it never removes a watch by itself. */
public class WatchPanelTest extends TestCase {

	private final List<String> removed = new ArrayList<>();
	private final WatchPanel panel = new WatchPanel(e -> { }, removed::add,
			(objectId, whenReady) -> whenReady.accept(List.of(new PropertyEntry("0",
					new RemoteValue("number", null, null, "1", 1, null, null), true, true, false))));

	private JTree tree() {
		final JTree tree = (JTree) ((JScrollPane) panel.getComponent(0)).getViewport().getView();
		tree.setSize(200, 400);
		return tree;
	}

	private Point firstRow() {
		tree();
		return panel.rowBounds(0).getLocation();
	}

	private static List<String> labels(final JPopupMenu menu) {
		final List<String> labels = new ArrayList<>();
		for (final Component c : menu.getComponents()) {
			if (c instanceof JMenuItem item) {
				labels.add(item.getText());
			}
		}
		return labels;
	}

	private static void click(final JPopupMenu menu, final String label) {
		for (final Component c : menu.getComponents()) {
			if (c instanceof JMenuItem item && item.getText().equals(label)) {
				item.doClick();
			}
		}
	}

	public void testRightClickingARowOffersToEditOrRemoveIt() {
		panel.add("a");
		panel.add("b");
		final JPopupMenu menu = panel.menuAt(firstRow());
		assertEquals(List.of("Edit…", "Remove", "Add…", "Remove all"), labels(menu));
		assertEquals(List.of(), removed);
		click(menu, "Remove");
		assertEquals(List.of("a"), removed);
		assertEquals(List.of("b"), panel.expressions());
	}

	public void testRightClickingBelowTheRowsTargetsNoRow() {
		panel.add("a");
		firstRow();
		final JPopupMenu menu = panel.menuAt(new Point(10, 300));
		assertEquals(List.of("Add…", "Remove all"), labels(menu));
		assertEquals(List.of("a"), panel.expressions());
	}

	public void testRemoveAllRemovesEveryWatch() {
		panel.add("a");
		panel.add("b");
		firstRow();
		click(panel.menuAt(new Point(10, 300)), "Remove all");
		assertEquals(List.of("a", "b"), removed);
		assertEquals(List.of(), panel.expressions());
	}

	public void testAnObjectValueOpensToShowItsProperties() {
		panel.add("items");
		panel.setValue("items", new RemoteValue("object", "array", "Array", "Array(1)", null, null, "obj-1"));
		assertEquals(List.of("items: Array(1)"), panel.rows());
		tree().expandRow(0);
		assertEquals(List.of("items: Array(1)", "0: 1"), panel.rows());
	}

	public void testAValueThatCannotBeEvaluatedIsSaid() {
		panel.add("nope");
		panel.setError("nope", "(unavailable)");
		assertEquals(List.of("nope: (unavailable)"), panel.rows());
	}

	public void testDetachingDropsTheValuesButNotTheExpressions() {
		panel.add("items");
		panel.setValue("items", new RemoteValue("object", "array", "Array", "Array(1)", null, null, "obj-1"));
		panel.clearValues();
		panel.forgetValues();
		assertEquals(List.of("items"), panel.rows());
		assertTrue(panel.isCurrent());
		assertEquals(List.of("items"), panel.expressions());
	}
}
