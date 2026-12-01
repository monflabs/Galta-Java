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

import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JMenuItem;
import java.util.function.Consumer;
import java.awt.geom.Rectangle2D;
import java.awt.event.MouseEvent;
import java.awt.Point;
import java.awt.Component;

import org.monflabs.js.debugger.ui.model.Breakpoint;
import org.monflabs.js.debugger.ui.model.PropertyEntry;
import org.monflabs.js.debugger.ui.model.RemoteValue;

import junit.framework.TestCase;

/**
 * The source view headless: the gutter toggle reaches the callback once, the
 * model reconciles dots, and the execution pointer leaves nothing behind.
 */
public class SourceViewTest extends TestCase {

	private static SourceView view(final List<String> toggles) {
		return new SourceView("file:///work/x.js", "var a = 1;\nvar b = 2;\nvar c = 3;\n",
				new Font(Font.MONOSPACED, Font.PLAIN, 12), false,
				(url, line) -> toggles.add(url + ":" + line));
	}

	public void testAGutterToggleReachesTheCallbackOnce() throws Exception {
		final List<String> toggles = new ArrayList<>();
		final SourceView view = view(toggles);
		// a user click is what RSTA turns into toggleBookmark; drive it directly
		view.gutter().toggleBookmark(1);
		assertEquals(List.of("file:///work/x.js:1"), toggles);
	}

	public void testSyncingBreakpointsDoesNotLoopBackAsToggles() throws Exception {
		final List<String> toggles = new ArrayList<>();
		final SourceView view = view(toggles);
		view.syncBreakpoints(List.of(new Breakpoint("file:///work/x.js", 2, null, true, "1", List.of())));
		// the dot was placed by the model, not the user: no callback
		assertTrue("unexpected toggles: " + toggles, toggles.isEmpty());
		assertEquals(1, view.gutter().getBookmarks().length);
	}

	public void testAResolvedLineMovesTheDot() throws Exception {
		final List<String> toggles = new ArrayList<>();
		final SourceView view = view(toggles);
		// requested line 0 but the server resolved it to line 1
		view.syncBreakpoints(List.of(new Breakpoint("file:///work/x.js", 0, null, true, "1", List.of(1))));
		assertEquals(1, view.gutter().getBookmarks().length);
		assertEquals(1, view.textArea().getLineOfOffset(view.gutter().getBookmarks()[0].getMarkedOffset()));
	}

	public void testABreakpointOnThePausedLineBecomesOneCombinedGlyph() {
		final List<String> toggles = new ArrayList<>();
		final SourceView view = view(toggles);
		view.setExecutionLine(1);
		// a breakpoint arrives on the very line the engine is paused on: the plain
		// dot is suppressed and a single arrow-over-dot glyph stands for both, so
		// there is exactly one icon on the line rather than two fighting for it
		view.syncBreakpoints(List.of(new Breakpoint("file:///work/x.js", 1, null, true, "1", List.of())));
		assertEquals(0, view.gutter().getBookmarks().length);
		assertTrue("the combined execution glyph is missing", view.hasExecutionMarker());
	}

	public void testABreakpointOnAnotherLineKeepsItsDotWhilePaused() throws Exception {
		final List<String> toggles = new ArrayList<>();
		final SourceView view = view(toggles);
		view.setExecutionLine(0);
		view.syncBreakpoints(List.of(new Breakpoint("file:///work/x.js", 2, null, true, "1", List.of())));
		// the arrow on line 0 and a plain dot on line 2 coexist
		assertTrue(view.hasExecutionMarker());
		assertEquals(1, view.gutter().getBookmarks().length);
		assertEquals(2, view.textArea().getLineOfOffset(view.gutter().getBookmarks()[0].getMarkedOffset()));
	}

	public void testTheExecutionPointerSetsAndClears() {
		final SourceView view = view(new ArrayList<>());
		view.setExecutionLine(1);
		view.clearExecutionLine();
		// the arrow lives as a tracking icon, not a bookmark; a cleared pointer leaves the bookmarks alone
		assertEquals(0, view.gutter().getBookmarks().length);
		// and setting it again does not accumulate
		view.setExecutionLine(2);
		view.setExecutionLine(0);
		view.clearExecutionLine();
		assertEquals(0, view.gutter().getBookmarks().length);
	}

	public void testTheExpressionUnderTheMouseIsTheIdentifierWithItsMembers() {
		final String line = "var x = obj.prop.leaf + a?.b + c[0].d + this.e; return 42;";
		assertEquals("obj.prop.leaf", SourceView.expressionAt(line, line.indexOf("leaf") + 1));
		assertEquals("obj.prop", SourceView.expressionAt(line, line.indexOf("prop")));
		assertEquals("obj", SourceView.expressionAt(line, line.indexOf("obj") + 2));
		// no optional chain or computed member: they could run code, or mean another thing
		assertEquals("b", SourceView.expressionAt(line, line.indexOf("b +")));
		assertEquals("d", SourceView.expressionAt(line, line.indexOf("d +")));
		assertEquals("this", SourceView.expressionAt(line, line.indexOf("this")));
		assertEquals("this.e", SourceView.expressionAt(line, line.indexOf("e;")));
		// a keyword, a number, an operator: nothing
		assertEquals(null, SourceView.expressionAt(line, line.indexOf("return")));
		assertEquals(null, SourceView.expressionAt(line, line.indexOf("42")));
		assertEquals(null, SourceView.expressionAt(line, line.indexOf("=")));
	}

	/** An inspector that answers at once, recording what it is asked: b is 2, c an object. */
	private static final class Answering implements SourceView.Inspector {
		final List<String> asked = new ArrayList<>();
		final List<String> watched = new ArrayList<>();

		@Override
		public void evaluate(final String expression, final Consumer<RemoteValue> whenReady) {
			asked.add(expression);
			whenReady.accept(
					switch (expression) {
						case "b" -> new RemoteValue("number", null, null, "2", 2, null, null);
						case "c" ->
								new RemoteValue(
										"object", null, "Object", "Object", null, null, "obj-c");
						default -> null;
					});
		}

		@Override
		public void fetch(final String objectId, final Consumer<List<PropertyEntry>> whenReady) {
			whenReady.accept(
					List.of(
							new PropertyEntry(
									"x",
									new RemoteValue("number", null, null, "1", 1, null, null),
									true,
									true,
									false)));
		}

		@Override
		public void addWatch(final String expression) {
			watched.add(expression);
		}
	}

	private static MouseEvent hoverAt(final SourceView view, final int offset) throws Exception {
		final Rectangle2D at = view.textArea().modelToView2D(offset);
		final Point point = new Point((int) at.getX() + 2, (int) at.getCenterY());
		return new MouseEvent(
				view.textArea(), MouseEvent.MOUSE_MOVED, 0, 0, point.x, point.y, 0, false);
	}

	public void testHoveringAVariableShowsItsValueOnceEvaluated() throws Exception {
		final SourceView view = view(new ArrayList<>());
		view.setSize(400, 300);
		view.doLayout();
		view.textArea().setSize(400, 300);
		final Answering inspector = new Answering();
		view.setInspector(inspector);
		final int b = view.textArea().getText().indexOf("b =");
		// the value is asked for, then shown when the mouse is over the variable again
		assertEquals(null, view.textArea().getToolTipText(hoverAt(view, b)));
		assertEquals("b: 2", view.textArea().getToolTipText(hoverAt(view, b)));
		assertEquals(List.of("b"), inspector.asked);
		// a new pause: asked again
		view.forgetHover();
		view.textArea().getToolTipText(hoverAt(view, b));
		assertEquals(List.of("b", "b"), inspector.asked);
	}

	public void testWithoutAnInspectorThereIsNoTooltip() throws Exception {
		final SourceView view = view(new ArrayList<>());
		view.textArea().setSize(400, 300);
		assertEquals(null, view.textArea().getToolTipText(hoverAt(view, 4)));
	}

	public void testTheSelectionIsAddedToTheWatchesFromTheContextMenu() {
		final SourceView view = view(new ArrayList<>());
		final Answering inspector = new Answering();
		view.setInspector(inspector);
		final String text = view.textArea().getText();
		view.textArea().select(text.indexOf("b"), text.indexOf("b") + 5);
		JMenuItem addWatch = null;
		for (final Component c : view.textArea().getPopupMenu().getComponents()) {
			if (c instanceof JMenuItem item && "Add to Watches".equals(item.getText())) {
				addWatch = item;
			}
		}
		assertTrue("no Add to Watches item", addWatch != null);
		addWatch.doClick();
		assertEquals(List.of("b = 2"), inspector.watched);
	}

	public void testHoveringAnObjectShowsItAsATreeThatOpens() throws Exception {
		final SourceView view = view(new ArrayList<>());
		view.textArea().setSize(400, 300);
		final Answering inspector = new Answering();
		view.setInspector(inspector);
		final int c = view.textArea().getText().indexOf("c =");
		// no text tooltip: a popup with the object, opened one level
		assertEquals(null, view.textArea().getToolTipText(hoverAt(view, c)));
		assertEquals(List.of("c: Object", "x: 1"), view.popupRows());
		assertEquals(null, view.textArea().getToolTipText(hoverAt(view, c)));
		// gone, it comes back on the same variable, from the same value
		view.hidePopup();
		assertEquals(null, view.popupRows());
		assertEquals(null, view.textArea().getToolTipText(hoverAt(view, c)));
		assertEquals(List.of("c: Object", "x: 1"), view.popupRows());
		assertEquals(List.of("c"), inspector.asked);
		// a new pause: gone
		view.forgetHover();
		assertEquals(null, view.popupRows());
	}
}
