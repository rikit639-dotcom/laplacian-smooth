/*
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (c) 2026 JOSM Plugin Builder
 */
package org.openstreetmap.josm.plugins.laplaciansmooth.gui;

import org.openstreetmap.josm.data.coor.EastNorth;
import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.OsmPrimitive;
import org.openstreetmap.josm.data.osm.Way;
import org.openstreetmap.josm.data.projection.Projection;
import org.openstreetmap.josm.data.projection.ProjectionRegistry;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.plugins.laplaciansmooth.algorithms.LineSmoother;
import org.openstreetmap.josm.spi.preferences.Config;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.openstreetmap.josm.tools.I18n.tr;
import static org.openstreetmap.josm.tools.I18n.trc;

public class LaplacianSmoothDialog extends JDialog {
    
    private final List<Way> originalWays;
    
    private JSlider iterationsSlider;
    private JLabel iterationsValueLabel;
    private JCheckBox autoIterationsCheckBox;
    private JSlider lambdaSlider;
    private JLabel lambdaValueLabel;
    private JCheckBox autoLambdaCheckBox;
    private JCheckBox preserveEndpointsCheckBox;
    private JCheckBox preserveCornersCheckBox;
    private JLabel cornerAngleLabel;
    private JSlider cornerAngleSlider;
    private AnglePreviewComponent cornerAnglePreview;
    private JCheckBox taubinCheckBox;

    private static class AnglePreviewComponent extends JComponent {
        private int angleDeg = 45;

        public AnglePreviewComponent() {
            setPreferredSize(new Dimension(24, 24));
            setMinimumSize(new Dimension(24, 24));
            setMaximumSize(new Dimension(24, 24));
        }

        public void setAngle(int deg) {
            this.angleDeg = deg;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            double cx = w * 0.45;
            double cy = h * 0.75;
            double r = Math.min(w, h) * 0.42;

            Color col = isEnabled() ? new Color(30, 136, 229) : UIManager.getColor("Label.disabledForeground");
            if (col == null) col = Color.GRAY;
            g2.setColor(col);
            g2.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            double x1 = cx - r;
            double y1 = cy;
            double rad = Math.toRadians(angleDeg);
            double x2 = cx + r * Math.cos(Math.PI - rad);
            double y2 = cy - r * Math.sin(Math.PI - rad);

            java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
            path.moveTo(x1, y1);
            path.lineTo(cx, cy);
            path.lineTo(x2, y2);
            g2.draw(path);

            g2.setColor(isEnabled() ? new Color(229, 57, 53) : col);
            g2.fill(new java.awt.geom.Ellipse2D.Double(cx - 2, cy - 2, 4, 4));
            g2.dispose();
        }
    }
    private JCheckBox protectSpecialPointsCheckBox;
    private JCheckBox increaseDensityCheckBox;
    private JSpinner stepSpinner;
    private JCheckBox autoStepCheckBox;
    
    public LaplacianSmoothDialog(List<Way> ways) {
        super(MainApplication.getMainFrame(), tr("Laplacian smoothing"), true);
        this.originalWays = ways;
        
        setLayout(new BorderLayout());
        setResizable(false);
        setMinimumSize(new Dimension(480, 400));
        
        initComponents();
        pack();
        setLocationRelativeTo(MainApplication.getMainFrame());
        loadSettings();
    }
    
    private void initComponents() {
        JPanel mainPanel = new JPanel();
        mainPanel.setLayout(new BoxLayout(mainPanel, BoxLayout.Y_AXIS));
        
        JPanel presetPanel = new JPanel(new GridLayout(1, 3, 6, 0));
        presetPanel.setBorder(BorderFactory.createTitledBorder(tr("Presets")));
        presetPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        
        JButton weakPresetButton = new JButton(trc("preset", "Weak"));
        JButton mediumPresetButton = new JButton(trc("preset", "Medium"));
        JButton strongPresetButton = new JButton(trc("preset", "Strong"));
        
        weakPresetButton.addActionListener(e -> setPreset(2, 0.3));
        mediumPresetButton.addActionListener(e -> setPreset(5, 0.5));
        strongPresetButton.addActionListener(e -> setPreset(10, 0.7));
        
        presetPanel.add(weakPresetButton);
        presetPanel.add(mediumPresetButton);
        presetPanel.add(strongPresetButton);
        
        JPanel iterationsPanel = new JPanel(new BorderLayout(10, 5));
        iterationsPanel.setBorder(BorderFactory.createTitledBorder(tr("Iterations")));
        iterationsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        
        iterationsSlider = new JSlider(1, 20, 5);
        iterationsSlider.setMajorTickSpacing(5);
        iterationsSlider.setMinorTickSpacing(1);
        iterationsSlider.setPaintTicks(true);
        iterationsSlider.setPaintLabels(true);
        iterationsSlider.addChangeListener(e -> {
            int val = iterationsSlider.getValue();
            iterationsValueLabel.setText(String.valueOf(val));
        });
        
        iterationsValueLabel = new JLabel("5", SwingConstants.CENTER);
        iterationsValueLabel.setPreferredSize(new Dimension(24, 25));
        autoIterationsCheckBox = new JCheckBox(tr("Auto"));
        
        JPanel iterationsSliderPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbcIter = new GridBagConstraints();
        gbcIter.gridy = 0;
        gbcIter.fill = GridBagConstraints.BOTH;
        gbcIter.weighty = 1.0;
        
        gbcIter.gridx = 0;
        gbcIter.weightx = 1.0;
        gbcIter.insets = new Insets(0, 0, 0, 0);
        iterationsSliderPanel.add(iterationsSlider, gbcIter);
        
        gbcIter.gridx = 1;
        gbcIter.weightx = 0.0;
        gbcIter.insets = new Insets(0, 2, 0, 4);
        iterationsSliderPanel.add(iterationsValueLabel, gbcIter);
        
        gbcIter.gridx = 2;
        gbcIter.insets = new Insets(0, 0, 0, 0);
        iterationsSliderPanel.add(autoIterationsCheckBox, gbcIter);
        
        iterationsPanel.add(iterationsSliderPanel, BorderLayout.CENTER);
        
        JPanel lambdaPanel = new JPanel(new BorderLayout(10, 5));
        lambdaPanel.setBorder(BorderFactory.createTitledBorder(tr("Strength (λ)")));
        lambdaPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        
        lambdaSlider = new JSlider(0, 100, 50);
        lambdaSlider.setMajorTickSpacing(25);
        lambdaSlider.setMinorTickSpacing(5);
        lambdaSlider.setPaintTicks(true);
        lambdaSlider.setPaintLabels(true);
        lambdaSlider.addChangeListener(e -> {
            int val = lambdaSlider.getValue();
            lambdaValueLabel.setText(String.format(java.util.Locale.US, "%.1f", val / 100.0));
        });
        
        lambdaValueLabel = new JLabel("0.5", SwingConstants.CENTER);
        lambdaValueLabel.setPreferredSize(new Dimension(24, 25));
        autoLambdaCheckBox = new JCheckBox(tr("Auto"));
        
        JPanel lambdaSliderPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbcLam = new GridBagConstraints();
        gbcLam.gridy = 0;
        gbcLam.fill = GridBagConstraints.BOTH;
        gbcLam.weighty = 1.0;
        
        gbcLam.gridx = 0;
        gbcLam.weightx = 1.0;
        gbcLam.insets = new Insets(0, 0, 0, 0);
        lambdaSliderPanel.add(lambdaSlider, gbcLam);
        
        gbcLam.gridx = 1;
        gbcLam.weightx = 0.0;
        gbcLam.insets = new Insets(0, 2, 0, 4);
        lambdaSliderPanel.add(lambdaValueLabel, gbcLam);
        
        gbcLam.gridx = 2;
        gbcLam.insets = new Insets(0, 0, 0, 0);
        lambdaSliderPanel.add(autoLambdaCheckBox, gbcLam);
        
        lambdaPanel.add(lambdaSliderPanel, BorderLayout.CENTER);
        
        JPanel optionsPanel = new JPanel();
        optionsPanel.setBorder(BorderFactory.createTitledBorder(tr("Options")));
        optionsPanel.setLayout(new BoxLayout(optionsPanel, BoxLayout.Y_AXIS));
        optionsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        
        preserveEndpointsCheckBox = new JCheckBox(tr("Preserve endpoints"));
        
        preserveCornersCheckBox = new JCheckBox(tr("Keep corners <"));
        cornerAngleLabel = new JLabel("45°");
        cornerAngleLabel.setPreferredSize(new Dimension(34, 24));
        cornerAngleSlider = new JSlider(15, 120, 45);
        cornerAngleSlider.setMinorTickSpacing(5);
        cornerAngleSlider.setSnapToTicks(true);
        cornerAngleSlider.setPreferredSize(new Dimension(80, 24));
        cornerAngleSlider.setMaximumSize(new Dimension(80, 24));
        cornerAnglePreview = new AnglePreviewComponent();
        cornerAnglePreview.setAngle(45);
        
        cornerAngleSlider.addChangeListener(e -> {
            int val = (cornerAngleSlider.getValue() / 5) * 5;
            cornerAngleLabel.setText(val + "°");
            cornerAnglePreview.setAngle(val);
        });
        
        JPanel cornerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        cornerRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        cornerRow.add(preserveCornersCheckBox);
        cornerRow.add(Box.createHorizontalStrut(6));
        cornerRow.add(cornerAngleLabel);
        cornerRow.add(Box.createHorizontalStrut(4));
        cornerRow.add(cornerAngleSlider);
        cornerRow.add(Box.createHorizontalStrut(8));
        cornerRow.add(cornerAnglePreview);

        preserveCornersCheckBox.addActionListener(e -> {
            boolean enabled = preserveCornersCheckBox.isSelected();
            cornerAngleLabel.setEnabled(enabled);
            cornerAngleSlider.setEnabled(enabled);
            cornerAnglePreview.setEnabled(enabled);
        });

        taubinCheckBox = new JCheckBox(tr("Preserve shape volume (Taubin method)"));
        protectSpecialPointsCheckBox = new JCheckBox(tr("Protect special points (junctions, tagged nodes)"));
        
        increaseDensityCheckBox = new JCheckBox(tr("Increase node density"));
        JLabel stepLabel = new JLabel(tr("Step (m)"));
        stepSpinner = new JSpinner(new SpinnerNumberModel(1.0, 0.1, 1000.0, 0.1));
        setupAutoClamp(stepSpinner, 0.1, 1000.0);
        stepSpinner.setMaximumSize(new Dimension(80, 24));
        autoStepCheckBox = new JCheckBox(tr("Auto"));
        
        JPanel densityRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        densityRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        densityRow.add(increaseDensityCheckBox);
        densityRow.add(Box.createHorizontalStrut(10));
        densityRow.add(stepLabel);
        densityRow.add(Box.createHorizontalStrut(5));
        densityRow.add(stepSpinner);
        densityRow.add(Box.createHorizontalStrut(8));
        densityRow.add(autoStepCheckBox);
        
        for (JComponent c : new JComponent[]{preserveEndpointsCheckBox, cornerRow, taubinCheckBox, protectSpecialPointsCheckBox}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            optionsPanel.add(c);
        }
        densityRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, densityRow.getPreferredSize().height));
        optionsPanel.add(densityRow);

        preserveEndpointsCheckBox.setSelected(true);
        preserveCornersCheckBox.setSelected(false);
        cornerAngleLabel.setEnabled(false);
        cornerAngleSlider.setEnabled(false);
        cornerAnglePreview.setEnabled(false);
        taubinCheckBox.setSelected(false);
        protectSpecialPointsCheckBox.setSelected(true);
        increaseDensityCheckBox.setSelected(false);
        autoStepCheckBox.setSelected(false);
        autoStepCheckBox.setEnabled(false);
        stepSpinner.setEnabled(false);
        
        increaseDensityCheckBox.addActionListener(e -> updateDensityAndLambdaState());
        autoStepCheckBox.addActionListener(e -> updateDensityAndLambdaState());
        
        JPanel buttonPanel = new JPanel(new GridLayout(1, 4, 8, 0));
        buttonPanel.setBorder(BorderFactory.createEmptyBorder(6, 10, 8, 10));
        JButton resetButton = new JButton(tr("Reset"));
        JButton applyButton = new JButton(tr("Apply"));
        JButton saveButton = new JButton(tr("Save"));
        JButton cancelButton = new JButton(tr("Cancel"));
        
        resetButton.addActionListener(this::resetToDefaults);
        applyButton.addActionListener(this::applyChanges);
        saveButton.addActionListener(this::saveSettings);
        cancelButton.addActionListener(e -> dispose());
        
        buttonPanel.add(resetButton);
        buttonPanel.add(applyButton);
        buttonPanel.add(saveButton);
        buttonPanel.add(cancelButton);
        
        presetPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, presetPanel.getPreferredSize().height));
        iterationsPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, iterationsPanel.getPreferredSize().height));
        lambdaPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, lambdaPanel.getPreferredSize().height));
        optionsPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, optionsPanel.getPreferredSize().height));
        
        mainPanel.add(presetPanel);
        mainPanel.add(iterationsPanel);
        mainPanel.add(lambdaPanel);
        mainPanel.add(optionsPanel);
        
        add(mainPanel, BorderLayout.CENTER);
        add(buttonPanel, BorderLayout.SOUTH);
        
        mainPanel.setFocusable(true);
        SwingUtilities.invokeLater(mainPanel::requestFocusInWindow);
    }
    
    private void updateDensityAndLambdaState() {
        boolean densityOn = increaseDensityCheckBox.isSelected();
        boolean autoStepOn = densityOn && autoStepCheckBox.isSelected();

        autoStepCheckBox.setEnabled(densityOn);
        if (!densityOn) {
            autoStepCheckBox.setSelected(false);
        }
        autoStepCheckBox.setForeground(densityOn ? UIManager.getColor("CheckBox.foreground") : UIManager.getColor("textInactiveText"));

        stepSpinner.setEnabled(densityOn && !autoStepCheckBox.isSelected());

        boolean lambdaSliderActive = !autoStepOn;
        boolean autoLambdaActive = !densityOn;

        lambdaSlider.setEnabled(lambdaSliderActive);
        lambdaValueLabel.setEnabled(lambdaSliderActive);
        lambdaValueLabel.setForeground(lambdaSliderActive ? UIManager.getColor("Label.foreground") : UIManager.getColor("textInactiveText"));

        if (!autoLambdaActive) {
            autoLambdaCheckBox.setSelected(false);
        }
        autoLambdaCheckBox.setEnabled(autoLambdaActive);
        autoLambdaCheckBox.setForeground(autoLambdaActive ? UIManager.getColor("CheckBox.foreground") : UIManager.getColor("textInactiveText"));

        boolean laplacianOnlyActive = !autoStepOn;
        taubinCheckBox.setEnabled(laplacianOnlyActive);
        taubinCheckBox.setForeground(laplacianOnlyActive ? UIManager.getColor("CheckBox.foreground") : UIManager.getColor("textInactiveText"));
        autoIterationsCheckBox.setEnabled(laplacianOnlyActive);
        autoIterationsCheckBox.setForeground(laplacianOnlyActive ? UIManager.getColor("CheckBox.foreground") : UIManager.getColor("textInactiveText"));
    }

    private void setPreset(int iterations, double lambda) {
        iterationsSlider.setValue(iterations);
        lambdaSlider.setValue((int)(lambda * 100));
    }
    
    private static int parseIntPref(String raw, int fallback, int min, int max) {
        try {
            int val = Integer.parseInt(raw.trim());
            return Math.max(min, Math.min(max, val));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static double parseDoublePref(String raw, double fallback, double min, double max) {
        try {
            double val = Double.parseDouble(raw.trim().replace(',', '.'));
            if (!Double.isFinite(val)) {
                return fallback;
            }
            return Math.max(min, Math.min(max, val));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private void loadSettings() {
        org.openstreetmap.josm.spi.preferences.IPreferences prefs = Config.getPref();
        
        int iterations = parseIntPref(prefs.get("laplacian_smooth.iterations", "5"), 5, 1, 20);
        boolean autoIterations = Boolean.parseBoolean(prefs.get("laplacian_smooth.auto_iterations", "false"));
        double lambda = parseDoublePref(prefs.get("laplacian_smooth.lambda", "0.5"), 0.5, 0.0, 1.0);
        boolean autoLambda = Boolean.parseBoolean(prefs.get("laplacian_smooth.auto_lambda", "false"));
        boolean preserveEndpoints = Boolean.parseBoolean(prefs.get("laplacian_smooth.preserve_endpoints", "true"));
        boolean preserveCorners = Boolean.parseBoolean(prefs.get("laplacian_smooth.preserve_corners", "false"));
        int cornerAngleRaw = parseIntPref(prefs.get("laplacian_smooth.corner_angle", "45"), 45, 15, 120);
        int cornerAngle = Math.max(15, Math.min(120, (cornerAngleRaw / 5) * 5));
        boolean useTaubin = Boolean.parseBoolean(prefs.get("laplacian_smooth.use_taubin", "false"));
        boolean protectSpecial = Boolean.parseBoolean(prefs.get("laplacian_smooth.protect_special", "true"));
        boolean increaseDensity = Boolean.parseBoolean(prefs.get("laplacian_smooth.increase_density", "false"));
        boolean autoStep = Boolean.parseBoolean(prefs.get("laplacian_smooth.auto_step", "false"));
        double step = parseDoublePref(prefs.get("laplacian_smooth.step", "1.0"), 1.0, 0.1, 1000.0);
        
        iterationsSlider.setValue(iterations);
        autoIterationsCheckBox.setSelected(autoIterations);
        lambdaSlider.setValue((int) Math.round(lambda * 100));
        autoLambdaCheckBox.setSelected(autoLambda);
        preserveEndpointsCheckBox.setSelected(preserveEndpoints);
        preserveCornersCheckBox.setSelected(preserveCorners);
        cornerAngleSlider.setValue(cornerAngle);
        cornerAngleLabel.setText(cornerAngle + "°");
        cornerAnglePreview.setAngle(cornerAngle);
        cornerAngleLabel.setEnabled(preserveCorners);
        cornerAngleSlider.setEnabled(preserveCorners);
        cornerAnglePreview.setEnabled(preserveCorners);
        taubinCheckBox.setSelected(useTaubin);
        protectSpecialPointsCheckBox.setSelected(protectSpecial);
        increaseDensityCheckBox.setSelected(increaseDensity);
        autoStepCheckBox.setSelected(autoStep);
        autoStepCheckBox.setEnabled(increaseDensity);
        stepSpinner.setValue(step);
        updateDensityAndLambdaState();
    }
    
    private void resetToDefaults(ActionEvent e) {
        iterationsSlider.setValue(5);
        autoIterationsCheckBox.setSelected(false);
        lambdaSlider.setValue(50);
        autoLambdaCheckBox.setSelected(false);
        preserveEndpointsCheckBox.setSelected(true);
        preserveCornersCheckBox.setSelected(false);
        cornerAngleSlider.setValue(45);
        cornerAngleLabel.setText("45°");
        cornerAnglePreview.setAngle(45);
        cornerAngleLabel.setEnabled(false);
        cornerAngleSlider.setEnabled(false);
        cornerAnglePreview.setEnabled(false);
        taubinCheckBox.setSelected(false);
        protectSpecialPointsCheckBox.setSelected(true);
        increaseDensityCheckBox.setSelected(false);
        autoStepCheckBox.setSelected(false);
        autoStepCheckBox.setEnabled(false);
        stepSpinner.setValue(1.0);
        updateDensityAndLambdaState();
    }
    
    private void saveSettings(ActionEvent e) {
        try {
            stepSpinner.commitEdit();
        } catch (Exception ignored) {}
        org.openstreetmap.josm.spi.preferences.IPreferences prefs = Config.getPref();
        
        prefs.put("laplacian_smooth.iterations", String.valueOf(iterationsSlider.getValue()));
        prefs.put("laplacian_smooth.auto_iterations", String.valueOf(autoIterationsCheckBox.isSelected()));
        prefs.put("laplacian_smooth.lambda", String.valueOf(lambdaSlider.getValue() / 100.0));
        prefs.put("laplacian_smooth.auto_lambda", String.valueOf(autoLambdaCheckBox.isSelected()));
        prefs.put("laplacian_smooth.preserve_endpoints", String.valueOf(preserveEndpointsCheckBox.isSelected()));
        prefs.put("laplacian_smooth.preserve_corners", String.valueOf(preserveCornersCheckBox.isSelected()));
        prefs.put("laplacian_smooth.corner_angle", String.valueOf((cornerAngleSlider.getValue() / 5) * 5));
        prefs.put("laplacian_smooth.use_taubin", String.valueOf(taubinCheckBox.isSelected()));
        prefs.put("laplacian_smooth.protect_special", String.valueOf(protectSpecialPointsCheckBox.isSelected()));
        prefs.put("laplacian_smooth.increase_density", String.valueOf(increaseDensityCheckBox.isSelected()));
        prefs.put("laplacian_smooth.auto_step", String.valueOf(autoStepCheckBox.isSelected()));
        prefs.put("laplacian_smooth.step", String.valueOf(stepSpinner.getValue()));
        
        JOptionPane.showMessageDialog(this, 
            tr("Settings saved by default"), 
            tr("Laplacian smoothing"), 
            JOptionPane.INFORMATION_MESSAGE);
    }
    
    private void applyChanges(ActionEvent e) {
        try {
            stepSpinner.commitEdit();
        } catch (Exception ignored) {}
        int iterations = iterationsSlider.getValue();
        boolean autoIterations = autoIterationsCheckBox.isSelected();
        double lambda = lambdaSlider.getValue() / 100.0;
        boolean autoLambda = autoLambdaCheckBox.isSelected();
        boolean preserveEndpoints = preserveEndpointsCheckBox.isSelected();
        boolean preserveCorners = preserveCornersCheckBox.isSelected();
        double cornerAngleThreshold = Math.toRadians((cornerAngleSlider.getValue() / 5) * 5);
        boolean useTaubin = taubinCheckBox.isSelected();
        boolean protectSpecial = protectSpecialPointsCheckBox.isSelected();
        boolean increaseDensity = increaseDensityCheckBox.isSelected();
        boolean autoStep = autoStepCheckBox.isSelected();
        double step = (Double) stepSpinner.getValue();
        
        final DataSet ds = MainApplication.getLayerManager().getEditDataSet();
        if (ds == null) {
            dispose();
            return;
        }
        final Projection proj = ProjectionRegistry.getProjection();
        ds.setSelected(new ArrayList<>(originalWays));

        int approxNodes = 0;
        for (Way way : originalWays) {
            approxNodes += way.getNodesCount();
        }
        final int mapCap = Math.max(16, (int) (approxNodes / 0.75f) + 1);
        final List<WaySnapshot> snapshots = new ArrayList<>(originalWays.size());
        final Map<Node, LatLon> origCoorsMap = new HashMap<>(mapCap);
        final Map<Node, Boolean> origModifiedMap = new HashMap<>(mapCap);
        final Map<Way, Node[]> oldWaysNodesMap = new HashMap<>();
        final Map<Way, Boolean> oldWaysModifiedMap = new HashMap<>();

        for (Way way : originalWays) {
            List<Node> nodes = new ArrayList<>(way.getNodes());
            int cnt = nodes.size();
            List<EastNorth> pts = new ArrayList<>(cnt);
            List<LatLon> coors = new ArrayList<>(cnt);
            boolean[] special = new boolean[cnt];
            for (int i = 0; i < cnt; i++) {
                Node n = nodes.get(i);
                EastNorth en = n.getEastNorth();
                LatLon ll = n.getCoor();
                pts.add(en);
                coors.add(ll);
                special[i] = n.isTagged() || hasMultipleParentWays(n);
                origCoorsMap.putIfAbsent(n, ll);
                origModifiedMap.putIfAbsent(n, n.isModified());
            }
            oldWaysNodesMap.put(way, nodes.toArray(new Node[0]));
            oldWaysModifiedMap.put(way, way.isModified());
            double enPerMeter = computeEastNorthPerMeter(pts, coors);
            snapshots.add(new WaySnapshot(way, nodes, pts, coors, way.isClosed(), special, enPerMeter));
        }

        setVisible(false);

        JDialog pd = new JDialog(MainApplication.getMainFrame(), tr("Laplacian smoothing"), false);
        pd.setResizable(false);
        pd.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JProgressBar bar = new JProgressBar(0, 100);
        bar.setStringPainted(true);
        bar.setString(tr("Calculating geometry..."));
        bar.setPreferredSize(new Dimension(300, 22));
        JButton cancelBtn = new JButton(tr("Cancel"));
        
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        
        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 12, 0);
        p.add(bar, gbc);
        
        gbc.gridy = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.CENTER;
        p.add(cancelBtn, gbc);
        
        pd.add(p, BorderLayout.CENTER);
        pd.pack();
        pd.setLocationRelativeTo(MainApplication.getMainFrame());
        
        final int passes = Math.min(4, Math.max(2, (int) Math.round(iterations / 2.0)));
        final int unitsPerWay = (increaseDensity && autoStep) ? passes : iterations;
        final int totalUnits = Math.max(1, snapshots.size() * unitsPerWay);
        final AtomicInteger completedUnits = new AtomicInteger(0);
        
        SwingWorker<BulkMoveCommand, Integer> worker = new SwingWorker<BulkMoveCommand, Integer>() {
            @Override
            protected BulkMoveCommand doInBackground() {
                int workerCap = Math.max(16, (int) (origCoorsMap.size() / 0.75f) + 1);
                Map<Node, EastNorth> singleMoves = new HashMap<>(workerCap);
                Map<Node, double[]> multiMoves = null;
                Set<Node> lockedNodes = new HashSet<>();
                Map<Way, List<Node>> newWayNodesMap = new HashMap<>();
                Set<Node> createdNodes = new HashSet<>();

                if (increaseDensity && autoStep) {
                    for (WaySnapshot snap : snapshots) {
                        if (isCancelled()) return null;

                        Set<Integer> fixedExtra = new HashSet<>();
                        for (int i = 0; i < snap.origNodes.size(); i++) {
                            if (protectSpecial && snap.isSpecial[i]) {
                                fixedExtra.add(i);
                                lockedNodes.add(snap.origNodes.get(i));
                            }
                        }

                        int doneBefore = completedUnits.get();
                        LineSmoother.ChaikinResult chaikin = LineSmoother.subdivideChaikinTracked(
                            snap.origPoints, snap.isClosed, passes, preserveEndpoints, preserveCorners,
                            cornerAngleThreshold, fixedExtra, snap.eastNorthPerMeter, this::isCancelled,
                            () -> publish(Math.min(100, completedUnits.incrementAndGet() * 100 / totalUnits))
                        );
                        if (chaikin == null || isCancelled()) return null;

                        int missing = (doneBefore + passes) - completedUnits.get();
                        if (missing > 0) {
                            publish(Math.min(100, completedUnits.addAndGet(missing) * 100 / totalUnits));
                        }

                        List<EastNorth> smoothPoints = chaikin.points;
                        int[] nodeMap = chaikin.nodeIndexMapping;

                        List<Node> finalWayNodes = new ArrayList<>();
                        int distinctSmooth = snap.isClosed ? Math.max(0, smoothPoints.size() - 1) : smoothPoints.size();
                        Set<Integer> assignedOrig = new HashSet<>();

                        for (int i = 0; i < distinctSmooth; i++) {
                            EastNorth pt = smoothPoints.get(i);
                            int origIdx = nodeMap[i];

                            if (origIdx >= 0 && origIdx < snap.origNodes.size() && !assignedOrig.contains(origIdx)) {
                                Node origNode = snap.origNodes.get(origIdx);
                                EastNorth origPt = snap.origPoints.get(origIdx);
                                boolean moved = pt.distance(origPt) > 1e-7 * snap.eastNorthPerMeter;
                                if (!moved && (fixedExtra.contains(origIdx) || (!snap.isClosed && preserveEndpoints && (origIdx == 0 || origIdx == snap.origNodes.size() - 1)))) {
                                    lockedNodes.add(origNode);
                                } else if (moved) {
                                    if (multiMoves != null && multiMoves.containsKey(origNode)) {
                                        double[] acc = multiMoves.get(origNode);
                                        acc[0] += pt.east();
                                        acc[1] += pt.north();
                                        acc[2] += 1.0;
                                    } else {
                                        EastNorth prevEn = singleMoves.putIfAbsent(origNode, pt);
                                        if (prevEn != null) {
                                            if (multiMoves == null) multiMoves = new HashMap<>();
                                            multiMoves.put(origNode, new double[]{prevEn.east() + pt.east(), prevEn.north() + pt.north(), 2.0});
                                            singleMoves.remove(origNode);
                                        }
                                    }
                                }
                                finalWayNodes.add(origNode);
                                assignedOrig.add(origIdx);
                            } else {
                                Node newNode = new Node(proj.eastNorth2latlon(pt));
                                createdNodes.add(newNode);
                                finalWayNodes.add(newNode);
                            }
                        }

                        if (snap.isClosed && !finalWayNodes.isEmpty()) {
                            finalWayNodes.add(finalWayNodes.get(0));
                        }
                        newWayNodesMap.put(snap.way, finalWayNodes);
                    }
                } else {
                    for (WaySnapshot snap : snapshots) {
                        if (isCancelled()) return null;

                        List<Node> densifiedNodes;
                        List<EastNorth> points;
                        Set<Integer> fixedExtra = new HashSet<>();

                        if (increaseDensity) {
                            densifiedNodes = new ArrayList<>();
                            points = new ArrayList<>();
                            double effectiveStep = step * snap.eastNorthPerMeter;
                            for (int i = 0; i < snap.origNodes.size() - 1; i++) {
                                Node n1 = snap.origNodes.get(i);
                                EastNorth e1 = snap.origPoints.get(i);
                                EastNorth e2 = snap.origPoints.get(i + 1);
                                if (protectSpecial && snap.isSpecial[i]) {
                                    fixedExtra.add(densifiedNodes.size());
                                    lockedNodes.add(n1);
                                }
                                densifiedNodes.add(n1);
                                points.add(e1);
                                double dist = e1.distance(e2);
                                int parts = (int) Math.round(dist / effectiveStep);
                                if (parts >= 2) {
                                    for (int k = 1; k < parts; k++) {
                                        double ratio = (double) k / parts;
                                        EastNorth en = new EastNorth(
                                            e1.east() + (e2.east() - e1.east()) * ratio,
                                            e1.north() + (e2.north() - e1.north()) * ratio
                                        );
                                        Node newNode = new Node(proj.eastNorth2latlon(en));
                                        createdNodes.add(newNode);
                                        densifiedNodes.add(newNode);
                                        points.add(en);
                                    }
                                }
                            }
                            int lastIdx = snap.origNodes.size() - 1;
                            Node lastNode = snap.origNodes.get(lastIdx);
                            if (protectSpecial && snap.isSpecial[lastIdx]) {
                                fixedExtra.add(densifiedNodes.size());
                                lockedNodes.add(lastNode);
                            }
                            densifiedNodes.add(lastNode);
                            points.add(snap.origPoints.get(lastIdx));
                        } else {
                            densifiedNodes = snap.origNodes;
                            points = snap.origPoints;
                            for (int i = 0; i < snap.origNodes.size(); i++) {
                                if (protectSpecial && snap.isSpecial[i]) {
                                    fixedExtra.add(i);
                                    lockedNodes.add(snap.origNodes.get(i));
                                }
                            }
                        }

                        if (!snap.isClosed && preserveEndpoints && densifiedNodes.size() >= 2) {
                            lockedNodes.add(densifiedNodes.get(0));
                            lockedNodes.add(densifiedNodes.get(densifiedNodes.size() - 1));
                        }
                        if (preserveCorners && densifiedNodes.size() >= 3) {
                            int cEnd = densifiedNodes.size() - 1;
                            int cStart = snap.isClosed ? 0 : 1;
                            for (int i = cStart; i < cEnd; i++) {
                                EastNorth prevPt = points.get(snap.isClosed ? (i - 1 + cEnd) % cEnd : i - 1);
                                EastNorth nextPt = points.get(snap.isClosed ? (i + 1) % cEnd : i + 1);
                                if (LineSmoother.calculateAngle(prevPt, points.get(i), nextPt) < cornerAngleThreshold) {
                                    lockedNodes.add(densifiedNodes.get(i));
                                }
                            }
                        }

                        int doneBefore = completedUnits.get();
                        List<EastNorth> result = LineSmoother.smoothLaplacianWithProgress(
                            points, iterations, lambda, autoIterations, autoLambda, preserveEndpoints,
                            preserveCorners, cornerAngleThreshold, useTaubin, snap.isClosed,
                            fixedExtra, snap.eastNorthPerMeter, this::isCancelled,
                            () -> publish(Math.min(100, completedUnits.incrementAndGet() * 100 / totalUnits))
                        );
                        if (result == null || isCancelled()) return null;

                        int missing = (doneBefore + iterations) - completedUnits.get();
                        if (missing > 0) {
                            publish(Math.min(100, completedUnits.addAndGet(missing) * 100 / totalUnits));
                        }

                        int limit = snap.isClosed && densifiedNodes.size() > 1 ? densifiedNodes.size() - 1 : densifiedNodes.size();
                        for (int i = 0; i < limit; i++) {
                            Node node = densifiedNodes.get(i);
                            EastNorth origPt = points.get(i);
                            EastNorth newPt = result.get(i);
                            if (newPt.distance(origPt) > 1e-7 * snap.eastNorthPerMeter) {
                                if (multiMoves != null && multiMoves.containsKey(node)) {
                                    double[] acc = multiMoves.get(node);
                                    acc[0] += newPt.east();
                                    acc[1] += newPt.north();
                                    acc[2] += 1.0;
                                } else {
                                    EastNorth prevEn = singleMoves.putIfAbsent(node, newPt);
                                    if (prevEn != null) {
                                        if (multiMoves == null) multiMoves = new HashMap<>();
                                        multiMoves.put(node, new double[]{prevEn.east() + newPt.east(), prevEn.north() + newPt.north(), 2.0});
                                        singleMoves.remove(node);
                                    }
                                }
                            }
                        }
                        if (increaseDensity) {
                            newWayNodesMap.put(snap.way, densifiedNodes);
                        }
                    }
                }

                Map<Node, LatLon> nodeMoves = new HashMap<>(Math.max(16, (int) ((singleMoves.size() + (multiMoves != null ? multiMoves.size() : 0)) / 0.75f) + 1));
                for (Map.Entry<Node, EastNorth> entry : singleMoves.entrySet()) {
                    Node node = entry.getKey();
                    if (lockedNodes.contains(node)) continue;
                    LatLon targetLl = proj.eastNorth2latlon(entry.getValue());
                    LatLon oldLl = origCoorsMap.get(node);
                    if (oldLl == null || createdNodes.contains(node) || !coordsNearlyEqual(oldLl, targetLl)) {
                        nodeMoves.put(node, targetLl);
                    }
                }
                if (multiMoves != null) {
                    for (Map.Entry<Node, double[]> entry : multiMoves.entrySet()) {
                        Node node = entry.getKey();
                        if (lockedNodes.contains(node)) continue;
                        double[] acc = entry.getValue();
                        EastNorth avg = new EastNorth(acc[0] / acc[2], acc[1] / acc[2]);
                        LatLon targetLl = proj.eastNorth2latlon(avg);
                        LatLon oldLl = origCoorsMap.get(node);
                        if (oldLl == null || createdNodes.contains(node) || !coordsNearlyEqual(oldLl, targetLl)) {
                            nodeMoves.put(node, targetLl);
                        }
                    }
                }

                Way[] ways = new Way[snapshots.size()];
                Node[][] newWaysNodes = new Node[snapshots.size()][];
                Node[][] oldWaysNodes = new Node[snapshots.size()][];
                boolean[] oldWaysModified = new boolean[snapshots.size()];
                boolean[] wayTopologyChanged = new boolean[snapshots.size()];
                boolean hasTopologyChanges = !createdNodes.isEmpty();

                for (int i = 0; i < snapshots.size(); i++) {
                    Way w = snapshots.get(i).way;
                    ways[i] = w;
                    Node[] oldArr = oldWaysNodesMap.get(w);
                    oldWaysNodes[i] = oldArr;
                    oldWaysModified[i] = Boolean.TRUE.equals(oldWaysModifiedMap.get(w));
                    List<Node> newList = newWayNodesMap.get(w);
                    if (newList == null) {
                        newWaysNodes[i] = oldArr;
                    } else {
                        Node[] newArr = newList.toArray(new Node[0]);
                        if (Arrays.equals(oldArr, newArr)) {
                            newWaysNodes[i] = oldArr;
                        } else {
                            newWaysNodes[i] = newArr;
                            wayTopologyChanged[i] = true;
                            hasTopologyChanges = true;
                        }
                    }
                }

                List<Node> activeCreated = new ArrayList<>();
                if (!createdNodes.isEmpty()) {
                    Set<Node> usedInWays = new HashSet<>();
                    for (Node[] arr : newWaysNodes) {
                        usedInWays.addAll(Arrays.asList(arr));
                    }
                    for (Node cn : createdNodes) {
                        if (usedInWays.contains(cn)) {
                            activeCreated.add(cn);
                        } else {
                            nodeMoves.remove(cn);
                        }
                    }
                }

                if (nodeMoves.isEmpty() && !hasTopologyChanges) {
                    return null;
                }

                Node[] nodes = nodeMoves.keySet().toArray(new Node[0]);
                LatLon[] targetCoords = new LatLon[nodes.length];
                LatLon[] oldCoords = new LatLon[nodes.length];
                boolean[] oldNodesModified = new boolean[nodes.length];
                for (int i = 0; i < nodes.length; i++) {
                    Node n = nodes[i];
                    targetCoords[i] = nodeMoves.get(n);
                    oldCoords[i] = origCoorsMap.getOrDefault(n, targetCoords[i]);
                    oldNodesModified[i] = Boolean.TRUE.equals(origModifiedMap.get(n));
                }

                return isCancelled() ? null : new BulkMoveCommand(
                    ds, nodes, targetCoords, oldCoords, oldNodesModified,
                    ways, newWaysNodes, oldWaysNodes, oldWaysModified,
                    wayTopologyChanged, activeCreated.toArray(new Node[0]), hasTopologyChanges
                );
            }

            @Override
            protected void process(List<Integer> chunks) {
                if (!chunks.isEmpty()) bar.setValue(chunks.get(chunks.size() - 1));
            }

            @Override
            protected void done() {
                pd.dispose();
                try {
                    BulkMoveCommand cmd = get();
                    if (cmd != null) {
                        org.openstreetmap.josm.data.UndoRedoHandler.getInstance().add(cmd);
                    }
                } catch (CancellationException ignored) {
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(
                        MainApplication.getMainFrame(),
                        ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName(),
                        tr("Laplacian smoothing"),
                        JOptionPane.ERROR_MESSAGE
                    );
                } finally {
                    dispose();
                }
            }
        };
        
        cancelBtn.addActionListener(ae -> worker.cancel(true));
        pd.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                worker.cancel(true);
            }
        });
        pd.setVisible(true);
        worker.execute();
    }

    private static boolean coordsNearlyEqual(LatLon a, LatLon b) {
        return Math.abs(a.lat() - b.lat()) <= 1e-9 && Math.abs(a.lon() - b.lon()) <= 1e-9;
    }

    private static boolean hasMultipleParentWays(Node n) {
        int count = 0;
        for (OsmPrimitive ref : n.getReferrers()) {
            if (ref instanceof Way) {
                if (++count > 1) return true;
            }
        }
        return false;
    }

    private static double computeEastNorthPerMeter(List<EastNorth> pts, List<LatLon> coors) {
        int segs = pts.size() - 1;
        if (segs <= 0) return 1.0;
        int stride = Math.max(1, segs / 64);
        double sumEN = 0.0;
        double sumM = 0.0;
        for (int i = 0; i < segs; i += stride) {
            double dm = coors.get(i).greatCircleDistance(coors.get(i + 1));
            if (dm >= 0.01) {
                double den = pts.get(i).distance(pts.get(i + 1));
                if (den > 0.0) {
                    sumEN += den;
                    sumM += dm;
                }
            }
        }
        if (sumM <= 0.0 && stride > 1) {
            for (int i = 0; i < segs; i++) {
                double dm = coors.get(i).greatCircleDistance(coors.get(i + 1));
                if (dm >= 0.01) {
                    double den = pts.get(i).distance(pts.get(i + 1));
                    if (den > 0.0) {
                        sumEN += den;
                        sumM += dm;
                    }
                }
            }
        }
        return (sumM > 0.0 && sumEN > 0.0) ? (sumEN / sumM) : 1.0;
    }

    private static final class WaySnapshot {
        final Way way;
        final List<Node> origNodes;
        final List<EastNorth> origPoints;
        final List<LatLon> origCoors;
        final boolean isClosed;
        final boolean[] isSpecial;
        final double eastNorthPerMeter;

        WaySnapshot(Way way, List<Node> origNodes, List<EastNorth> origPoints, List<LatLon> origCoors,
                    boolean isClosed, boolean[] isSpecial, double eastNorthPerMeter) {
            this.way = way;
            this.origNodes = origNodes;
            this.origPoints = origPoints;
            this.origCoors = origCoors;
            this.isClosed = isClosed;
            this.isSpecial = isSpecial;
            this.eastNorthPerMeter = eastNorthPerMeter;
        }
    }

    private static class BulkMoveCommand extends org.openstreetmap.josm.command.Command {
        private final Node[] nodes;
        private final LatLon[] newCoords, oldCoords;
        private final boolean[] oldNodesModified;
        private final Way[] ways;
        private final Node[][] newWaysNodes, oldWaysNodes;
        private final boolean[] oldWaysModified;
        private final boolean[] wayTopologyChanged;
        private final Node[] createdNodes;
        private final boolean hasTopologyChanges;
        private final List<OsmPrimitive> participatingPrimitives;
        private final List<OsmPrimitive> precalcModified;
        private final List<OsmPrimitive> precalcAdded;

        public BulkMoveCommand(DataSet ds, Node[] nodes, LatLon[] target, LatLon[] oldCoords, boolean[] oldNodesModified,
                               Way[] ways, Node[][] newWaysNodes, Node[][] oldWaysNodes, boolean[] oldWaysModified,
                               boolean[] wayTopologyChanged, Node[] created, boolean hasTopologyChanges) {
            super(ds);
            this.nodes = nodes;
            this.newCoords = target;
            this.oldCoords = oldCoords;
            this.oldNodesModified = oldNodesModified;
            this.ways = ways;
            this.newWaysNodes = newWaysNodes;
            this.oldWaysNodes = oldWaysNodes;
            this.oldWaysModified = oldWaysModified;
            this.wayTopologyChanged = wayTopologyChanged;
            this.createdNodes = created;
            this.hasTopologyChanges = hasTopologyChanges;

            List<OsmPrimitive> allPrimitives = new ArrayList<>(ways.length + nodes.length);
            allPrimitives.addAll(Arrays.asList(ways));
            allPrimitives.addAll(Arrays.asList(nodes));
            this.participatingPrimitives = Collections.unmodifiableList(allPrimitives);

            Set<Node> createdSet = new HashSet<>(Arrays.asList(createdNodes));
            List<OsmPrimitive> mod = new ArrayList<>();
            if (hasTopologyChanges) {
                for (int i = 0; i < ways.length; i++) {
                    if (wayTopologyChanged[i]) mod.add(ways[i]);
                }
            }
            for (Node n : nodes) {
                if (!createdSet.contains(n)) mod.add(n);
            }
            this.precalcModified = Collections.unmodifiableList(mod);
            this.precalcAdded = Collections.unmodifiableList(Arrays.asList(createdNodes));
        }

        @Override
        public boolean executeCommand() {
            DataSet ds = getAffectedDataSet();
            if (ds == null) return false;
            ds.beginUpdate();
            try {
                for (int i = 0; i < ways.length; i++) {
                    ways[i].setNodes(Collections.emptyList());
                }
                if (hasTopologyChanges) {
                    for (Node n : createdNodes) {
                        if (n.getDataSet() == null) ds.addPrimitive(n);
                        n.setDeleted(false);
                    }
                }
                for (int i = 0; i < nodes.length; i++) {
                    nodes[i].setCoor(newCoords[i]);
                    nodes[i].setModified(true);
                }
                for (int i = 0; i < ways.length; i++) {
                    ways[i].setNodes(Arrays.asList(newWaysNodes[i]));
                    ways[i].setModified(wayTopologyChanged[i] || oldWaysModified[i]);
                }
            } finally {
                ds.endUpdate();
            }
            return true;
        }

        @Override
        public void undoCommand() {
            DataSet ds = getAffectedDataSet();
            if (ds == null) return;
            ds.beginUpdate();
            try {
                for (int i = 0; i < ways.length; i++) {
                    ways[i].setNodes(Collections.emptyList());
                }
                for (int i = 0; i < nodes.length; i++) {
                    nodes[i].setCoor(oldCoords[i]);
                    nodes[i].setModified(oldNodesModified[i]);
                }
                for (int i = 0; i < ways.length; i++) {
                    ways[i].setNodes(Arrays.asList(oldWaysNodes[i]));
                    ways[i].setModified(oldWaysModified[i]);
                }
                if (hasTopologyChanges) {
                    for (Node n : createdNodes) {
                        if (n.getDataSet() != null) ds.removePrimitive(n);
                    }
                }
            } finally {
                ds.endUpdate();
            }
        }

        @Override
        public void fillModifiedData(java.util.Collection<OsmPrimitive> m,
                                     java.util.Collection<OsmPrimitive> d,
                                     java.util.Collection<OsmPrimitive> a) {
            if (m != null) m.addAll(precalcModified);
            if (a != null) a.addAll(precalcAdded);
        }

        @Override
        public String getDescriptionText() {
            return tr("Laplacian smoothing ({0} lines)", ways.length);
        }

        @Override
        public java.util.Collection<OsmPrimitive> getParticipatingPrimitives() {
            return participatingPrimitives;
        }
    }

    private void setupAutoClamp(JSpinner spinner, double min, double max) {
        JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor) spinner.getEditor();
        JFormattedTextField field = editor.getTextField();
        javax.swing.Timer timer = new javax.swing.Timer(1000, e -> {
            if (!field.isFocusOwner()) {
                return;
            }
            try {
                String text = field.getText().trim().replace(',', '.');
                if (!text.isEmpty()) {
                    double dVal = Double.parseDouble(text);
                    if (dVal < min) {
                        spinner.setValue(min);
                    } else if (dVal > max) {
                        spinner.setValue(max);
                    } else {
                        spinner.setValue(dVal);
                    }
                }
            } catch (Exception ex) {
                try { spinner.commitEdit(); } catch (Exception ignored) {}
            }
        });
        timer.setRepeats(false);
        field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void trigger() {
                if (field.isFocusOwner()) {
                    timer.restart();
                }
            }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { trigger(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { trigger(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { trigger(); }
        });
    }
}
