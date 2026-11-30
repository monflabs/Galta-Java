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

import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import org.monflabs.js.debugger.ui.model.CallFrame;
import org.monflabs.js.debugger.ui.model.Scope;

/**
 * The selected frame's scopes as an expandable tree, like Chrome's Scope pane. Each scope and each
 * object is a node whose children are fetched when it is opened. A new pause or frame is merged
 * into the tree, which keeps open what was open; on resume the tree is kept, greyed, until the next
 * pause.
 */
final class ScopesPanel extends JPanel {
    private static final long serialVersionUID = 1L;

    private final transient PropertyTree tree;

    ScopesPanel(final PropertyTree.PropertySupplier properties) {
        super(new BorderLayout());
        tree = new PropertyTree(properties);
        add(new JScrollPane(tree.tree), BorderLayout.CENTER);
    }

    /** Shows a frame's scope chain. */
    void setFrame(final CallFrame frame) {
        final List<PropertyTree.Row> rows = new ArrayList<>();
        String innermost = null;
        if (frame != null) {
            // several scopes can have the same label (closures): the nth of a label is its key
            final Map<String, Integer> seen = new HashMap<>();
            for (final Scope scope : frame.scopeChain()) {
                final String label = scope.label();
                final int nth = seen.merge(label, 1, Integer::sum);
                final String key = nth == 1 ? label : label + "#" + nth;
                rows.add(new PropertyTree.Row(key, label, scope.object()));
                if (innermost == null
                        && !"global".equals(scope.type())
                        && scope.object() != null
                        && scope.object().expandable()) {
                    innermost = key;
                }
            }
        }
        tree.setStale(false);
        tree.setRows(rows);
        if (innermost != null) {
            // the innermost scope opened the first time, as in Chrome: its variables are what one
            // looks for; closed by the user, it stays closed
            tree.openFirstTime(innermost);
        }
    }

    /** Shows the scopes as stale (resume): the next pause merges its own into them. */
    void clear() {
        tree.setStale(true);
    }

    /**
     * Empties the pane (detach). What was open is still remembered, for the next connection's
     * scopes.
     */
    void reset() {
        tree.setStale(false);
        tree.setRows(List.of());
    }

    /** The labels of the shown rows, scopes and their opened properties, for the tests. */
    List<String> rows() {
        return tree.rows();
    }

    /** Opens a shown row, as a click does, for the tests. */
    void expandRow(final int row) {
        tree.tree.expandRow(row);
    }

    /** Whether the rows are shown as current, for the tests. */
    boolean isCurrent() {
        return tree.tree.isEnabled();
    }
}
