
/*
 * Flood Victim Rescue and Relief Network: Intelligent Flood Relief Allocation & Resource Management System
 *
 * Everything lives in this single file / single public class (all other classes are nested inside it).
 *
 *   Run GUI     :  javac FloodVictimRescueAndReliefNetwork.java  &&  java FloodVictimRescueAndReliefNetwork
 *   Run console :  java FloodVictimRescueAndReliefNetwork console
 *
 * FEATURES
 *   1) Reports page: Daily / Weekly / Monthly PDF (volunteers, food/water/medicine supply, allocation,
 *      signed relief with signatures, pending families, activity log). Download with one click.
 *   2) Beneficiaries: relief becomes RECEIVED automatically when the family signs. No signature = PENDING.
 *   3) Data (activity log + signatures + family accounts) is saved in the "data" folder.
 *   4) Animated welcome screen, colourful dashboard, animated banner, gradient KPI cards, pulsing live chip.
 *   5) LOGIN: Admin (admin / admin123) or Family (create your own account, password stored as SHA-256 hash).
 *   6) ROUTE MAP page: interactive Bangladesh map showing which volunteer goes from which place to which area
 *      (curved line or real road path). Just type the places: the road distance and travel time are found
 *      automatically from OSRM / OpenStreetMap road data (no API key, results are saved in data/routes_cache.txt).
 *      Map controls: zoom, pan, curved or real-road route. "Open in Google Maps" opens the route in your browser.
 */
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Scanner;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.table.*;

import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.Locale;
import java.util.regex.Matcher;

public class FloodVictimRescueAndReliefNetwork {

    /**
     * The project name, shown in the window titles, login, banner, reports and PDF.
     */
    static final String APP_NAME = "Flood Victim Rescue and Relief Network";

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("console"))
            ConsoleApp.run();
        else
            GuiMain.launch();
    }

    /** Number formatting that is always plain ASCII (safe for the PDF writer). */
    static String fmt(long v) {
        return String.format(Locale.US, "%,d", v);
    }

    enum ResourceType {
        FOOD("Food packets"), WATER("Water bottles"), MEDICINE("Medicine kits");

        private final String label;

        ResourceType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * Report period: Daily = today, Weekly = last 7 days, Monthly = last 30 days.
     */
    enum Period {
        DAILY("Daily", 1), WEEKLY("Weekly", 7), MONTHLY("Monthly", 30);

        private final String label;
        private final int days;

        Period(String label, int days) {
            this.label = label;
            this.days = days;
        }

        public String label() {
            return label;
        }

        public LocalDateTime start() {
            return LocalDate.now().minusDays(days - 1L).atStartOfDay();
        }

        public String range() {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
            String to = LocalDate.now().format(f);
            return days == 1 ? to : start().toLocalDate().format(f) + " to " + to;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * One line of the activity history (used by the daily / weekly / monthly
     * reports).
     */
    static class LogEntry {
        final LocalDateTime time;
        final String category, text;

        LogEntry(LocalDateTime time, String category, String text) {
            this.time = time;
            this.category = category;
            this.text = text;
        }
    }

    // ---------- signature helpers (a signature = list of strokes, each stroke =
    // list of {x, y} points) ----------
    static int[] sigBounds(List<ArrayList<int[]>> strokes) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (ArrayList<int[]> s : strokes)
            for (int[] p : s) {
                minX = Math.min(minX, p[0]);
                maxX = Math.max(maxX, p[0]);
                minY = Math.min(minY, p[1]);
                maxY = Math.max(maxY, p[1]);
            }
        if (minX == Integer.MAX_VALUE)
            return new int[] { 0, 0, 1, 1 };
        return new int[] { minX, minY, maxX, maxY };
    }

    static String encodeStrokes(List<ArrayList<int[]>> strokes) {
        if (strokes == null || strokes.isEmpty())
            return "-";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < strokes.size(); i++) {
            if (i > 0)
                sb.append('|');
            ArrayList<int[]> s = strokes.get(i);
            for (int k = 0; k < s.size(); k++) {
                if (k > 0)
                    sb.append(';');
                sb.append(s.get(k)[0]).append(',').append(s.get(k)[1]);
            }
        }
        return sb.toString();
    }

    static ArrayList<ArrayList<int[]>> decodeStrokes(String text) {
        ArrayList<ArrayList<int[]>> out = new ArrayList<>();
        if (text == null || text.isEmpty() || text.equals("-"))
            return out;
        for (String s : text.split("\\|")) {
            ArrayList<int[]> st = new ArrayList<>();
            for (String pt : s.split(";")) {
                String[] xy = pt.split(",");
                if (xy.length == 2)
                    st.add(new int[] { Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim()) });
            }
            if (!st.isEmpty())
                out.add(st);
        }
        return out;
    }

    /** A stock of one relief item type. */
    static class Resource {
        private final ResourceType type;
        private int quantity;

        public Resource(ResourceType type, int quantity) {
            this.type = type;
            this.quantity = quantity;
        }

        public ResourceType getType() {
            return type;
        }

        public int getQuantity() {
            return quantity;
        }

        public void setQuantity(int q) {
            this.quantity = Math.max(0, q);
        }

        public void deduct(int q) {
            this.quantity = Math.max(0, quantity - q);
        }

        @Override
        public String toString() {
            return type.label() + ": " + quantity;
        }
    }

    /** Abstract base class for people in the system (inheritance + abstraction). */
    static abstract class Person {
        private final String name;
        private final String id;
        private String location;

        protected Person(String name, String id, String location) {
            this.name = name;
            this.id = id;
            this.location = location;
        }

        public String getName() {
            return name;
        }

        public String getId() {
            return id;
        }

        public String getLocation() {
            return location;
        }

        public void setLocation(String location) {
            this.location = location;
        }

        /** Polymorphic: each subclass describes itself differently. */
        public abstract String describe();

        public abstract String role();

        @Override
        public String toString() {
            return describe();
        }
    }

    static class Beneficiary extends Person {
        private final int familyMembers;
        private boolean receivedRelief; // becomes true ONLY when the beneficiary signs
        private LocalDateTime signedAt;
        private ArrayList<ArrayList<int[]>> signature = new ArrayList<>();
        private String typedSign = ""; // console fallback: name typed as signature
        private String passHash = ""; // the family's own password (stored as a SHA-256 hash)

        /**
         * Hash-table key: same name in the same area is treated as the same
         * beneficiary.
         */
        public static String key(String name, String area) {
            return (name.trim() + "|" + area.trim()).toLowerCase();
        }

        public Beneficiary(String name, String area, int familyMembers) {
            super(name.trim(), key(name, area), area.trim());
            this.familyMembers = familyMembers;
        }

        public int getFamilyMembers() {
            return familyMembers;
        }

        public boolean hasReceivedRelief() {
            return receivedRelief;
        }

        public LocalDateTime getSignedAt() {
            return signedAt;
        }

        public ArrayList<ArrayList<int[]>> getSignature() {
            return signature;
        }

        public String getTypedSign() {
            return typedSign;
        }

        // NOTE: the "#floodaid" salt is kept on purpose so that password hashes saved
        // earlier still work.
        static String hash(String s) {
            try {
                byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                        .digest((s + "#floodaid").getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (byte x : d)
                    sb.append(String.format("%02x", x));
                return sb.toString();
            } catch (Exception e) {
                return Integer.toHexString(s.hashCode());
            }
        }

        public boolean hasPassword() {
            return !passHash.isEmpty();
        }

        public void setPassword(String plain) {
            passHash = hash(plain);
        }

        public void setPasswordHash(String h) {
            passHash = h == null ? "" : h;
        }

        public String getPasswordHash() {
            return passHash;
        }

        public boolean checkPassword(String plain) {
            return hasPassword() && passHash.equals(hash(plain));
        }

        /** Signing is the only way a beneficiary becomes "received". */
        public void sign(ArrayList<ArrayList<int[]>> strokes, String typed, LocalDateTime when) {
            this.signature = strokes == null ? new ArrayList<>() : strokes;
            this.typedSign = typed == null ? "" : typed.trim();
            this.signedAt = when;
            this.receivedRelief = true;
        }

        @Override
        public String role() {
            return "Beneficiary";
        }

        @Override
        public String describe() {
            return String.format("%-18s Area:%-16s Family:%-2d Relief:%s",
                    getName(), getLocation(), familyMembers, receivedRelief ? "RECEIVED (signed)" : "pending");
        }
    }

    static class Volunteer extends Person {
        private final String skill;
        private boolean available = true;
        private String assignedArea = "-";

        public Volunteer(String name, String id, String location, String skill) {
            super(name, id, location);
            this.skill = skill;
        }

        public String getSkill() {
            return skill;
        }

        public boolean isAvailable() {
            return available;
        }

        public String getAssignedArea() {
            return assignedArea;
        }

        public void assign(String area) {
            available = false;
            assignedArea = area;
        }

        public void release() {
            available = true;
            assignedArea = "-";
        }

        @Override
        public String role() {
            return "Volunteer";
        }

        @Override
        public String describe() {
            return String.format("%-14s ID:%-5s Base:%-14s Skill:%-10s Status:%s",
                    getName(), getId(), getLocation(), skill,
                    available ? "AVAILABLE" : "ASSIGNED to " + assignedArea);
        }
    }

    /** Relief issued to one beneficiary family (created when the family signs). */
    static class ReliefPackage {
        private final String beneficiaryName, area, typed;
        private final int family, food, water, medicine;
        private final LocalDateTime time;
        private final ArrayList<ArrayList<int[]>> signature;

        public ReliefPackage(Beneficiary b) {
            this.beneficiaryName = b.getName();
            this.area = b.getLocation();
            this.family = b.getFamilyMembers();
            this.food = family; // 1 food packet per person
            this.water = family * 2; // 2 water bottles per person
            this.medicine = 1; // 1 medicine kit per family
            this.time = b.getSignedAt() == null ? LocalDateTime.now() : b.getSignedAt();
            this.signature = b.getSignature();
            this.typed = b.getTypedSign();
        }

        @Override
        public String toString() {
            return String.format("%s (%s): food=%d, water=%d, medicine=%d", beneficiaryName, area, food, water,
                    medicine);
        }
    }

    static class Area {
        private final String name;
        private int population, affected, severity /* 1-10 */, vulnerable;
        private final int[] required = new int[3];
        private final int[] available = new int[3];
        private final int[] allocated = new int[3];
        private String neededSkill;
        private String assignedVolunteer = "-";
        private double priority;

        public Area(String name, int population, int affected, int severity, int vulnerable,
                int foodReq, int foodHave, int waterReq, int waterHave, int medReq, int medHave,
                String neededSkill) {
            this.name = name;
            this.population = population;
            this.affected = affected;
            this.severity = severity;
            this.vulnerable = vulnerable;
            this.neededSkill = neededSkill;
            required[0] = foodReq;
            available[0] = foodHave;
            required[1] = waterReq;
            available[1] = waterHave;
            required[2] = medReq;
            available[2] = medHave;
        }

        public String getName() {
            return name;
        }

        public int getPopulation() {
            return population;
        }

        public int getAffected() {
            return affected;
        }

        public int getSeverity() {
            return severity;
        }

        public int getVulnerable() {
            return vulnerable;
        }

        public String getNeededSkill() {
            return neededSkill;
        }

        public double getPriority() {
            return priority;
        }

        public void setPriority(double p) {
            priority = p;
        }

        public String getAssignedVolunteer() {
            return assignedVolunteer;
        }

        public void setAssignedVolunteer(String v) {
            assignedVolunteer = v;
        }

        public void update(int affected, int severity) {
            this.affected = affected;
            this.severity = severity;
        }

        // ---- live data (filled from LiveFeed readings) ----
        private double rainPast = Double.NaN, rainNext = Double.NaN, flowRatio = Double.NaN;
        private String trend = "-";
        private boolean live;

        public void setNumbers(int affected, int severity, int vulnerable, int foodReq, int waterReq, int medReq,
                int foodHave, int waterHave, int medHave) {
            this.affected = affected;
            this.severity = severity;
            this.vulnerable = vulnerable;
            required[0] = foodReq;
            required[1] = waterReq;
            required[2] = medReq;
            available[0] = foodHave;
            available[1] = waterHave;
            available[2] = medHave;
        }

        public void setLiveInfo(double rainPast, double rainNext, double flowRatio, String trend, boolean live) {
            this.rainPast = rainPast;
            this.rainNext = rainNext;
            this.flowRatio = flowRatio;
            this.trend = trend;
            this.live = live;
        }

        public boolean isLive() {
            return live;
        }

        public String rainText() {
            return Double.isNaN(rainPast) ? "-"
                    : String.format("%.0f / %.0f mm", rainPast, Double.isNaN(rainNext) ? 0 : rainNext);
        }

        public String riverText() {
            return Double.isNaN(flowRatio) ? "-" : String.format(Locale.ROOT, "x%.1f %s", flowRatio, trend);
        }

        public String liveSummary() {
            return live ? "rain " + rainText() + ", river " + riverText() : "estimate (no live data)";
        }

        public int required(ResourceType t) {
            return required[t.ordinal()];
        }

        public int have(ResourceType t) {
            return available[t.ordinal()];
        }

        public int allocated(ResourceType t) {
            return allocated[t.ordinal()];
        }

        public void addAllocated(ResourceType t, int q) {
            allocated[t.ordinal()] += q;
        }

        public void clearAllocated() {
            java.util.Arrays.fill(allocated, 0);
        }

        /**
         * Shortage as a percentage of requirement before any relief allocation (0-100).
         */
        public double shortagePercent(ResourceType t) {
            int i = t.ordinal();
            if (required[i] <= 0)
                return 0;
            return 100.0 * Math.max(0, required[i] - available[i]) / required[i];
        }

        /** Units still missing after existing stock and allocated relief. */
        public int need(ResourceType t) {
            int i = t.ordinal();
            return Math.max(0, required[i] - available[i] - allocated[i]);
        }

        @Override
        public String toString() {
            return String.format("%-16s Pop:%-6d Affected:%-6d Severity:%-2d Vulnerable:%-5d Priority:%.1f",
                    name, population, affected, severity, vulnerable, priority);
        }
    }

    /**
     * PriorityScore = W1*A + W2*S + W3*F + W4*W + W5*M + W6*V, each factor scaled
     * to 0-100.
     */
    static class PriorityCalculator {
        private final double[] w = { 0.20, 0.20, 0.15, 0.15, 0.15, 0.15 }; // sum = 1.0

        public void calculateAll(List<Area> areas) {
            int maxAffected = 1;
            for (Area a : areas)
                maxAffected = Math.max(maxAffected, a.getAffected());
            for (Area a : areas) {
                double A = 100.0 * a.getAffected() / maxAffected;
                double S = a.getSeverity() * 10.0;
                double F = a.shortagePercent(ResourceType.FOOD);
                double W = a.shortagePercent(ResourceType.WATER);
                double M = a.shortagePercent(ResourceType.MEDICINE);
                double V = a.getAffected() == 0 ? 0
                        : 100.0 * Math.min(a.getVulnerable(), a.getAffected()) / a.getAffected();
                a.setPriority(w[0] * A + w[1] * S + w[2] * F + w[3] * W + w[4] * M + w[5] * V);
            }
        }
    }

    /**
     * Greedy allocation of limited stock to areas that are already in priority
     * order.
     */
    static class ResourceAllocator {
        public enum Mode {
            /** Fill the most urgent area completely, then the next, and so on. */
            GREEDY,
            /**
             * Round 1: each area (by priority) gets up to 50% of its need. Round 2:
             * leftovers by priority.
             */
            BALANCED
        }

        public int[] plan(List<Area> ranked, ResourceType type, int stock, Mode mode) {
            int[] out = new int[ranked.size()];
            int left = stock;
            if (mode == Mode.BALANCED) {
                for (int i = 0; i < out.length && left > 0; i++) {
                    int give = Math.min(left, (int) Math.ceil(ranked.get(i).need(type) * 0.5));
                    out[i] += give;
                    left -= give;
                }
            }
            for (int i = 0; i < out.length && left > 0; i++) {
                int give = Math.min(left, ranked.get(i).need(type) - out[i]);
                out[i] += give;
                left -= give;
            }
            return out;
        }

        /** Applies a plan to the areas and returns the amount actually used. */
        public int apply(List<Area> ranked, ResourceType type, int[] plan) {
            int used = 0;
            for (int i = 0; i < plan.length; i++) {
                ranked.get(i).addAllocated(type, plan[i]);
                used += plan[i];
            }
            return used;
        }
    }

    /**
     * What one "Allocate" run did: which resources, which mode, and how much each
     * area received.
     */
    static class AllocResult {
        final ResourceAllocator.Mode mode;
        final boolean[] sel;
        final String time;
        final LocalDateTime when = LocalDateTime.now();
        final ArrayList<String> areas = new ArrayList<>();
        final ArrayList<Double> prio = new ArrayList<>();
        final int[][] given;
        final int[] before = new int[3], used = new int[3], after = new int[3], need = new int[3];

        AllocResult(ResourceAllocator.Mode mode, boolean[] sel, List<Area> ranked) {
            this.mode = mode;
            this.sel = sel.clone();
            this.time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
            this.given = new int[3][ranked.size()];
            for (Area a : ranked) {
                areas.add(a.getName());
                prio.add(a.getPriority());
            }
        }

        /**
         * Units given to area i for resource t, or -1 when that resource was not part
         * of this run.
         */
        int cell(int t, int i) {
            return sel[t] ? given[t][i] : -1;
        }

        String modeName() {
            return mode == ResourceAllocator.Mode.GREEDY ? "Greedy (most urgent first)" : "Balanced greedy (50% first)";
        }

        String resourceNames() {
            StringBuilder sb = new StringBuilder();
            for (ResourceType t : ResourceType.values())
                if (sel[t.ordinal()]) {
                    if (sb.length() > 0)
                        sb.append(", ");
                    sb.append(t.label());
                }
            return sb.toString();
        }

        String title() {
            return "Last run: " + resourceNames() + "  |  " + modeName() + "  |  " + time;
        }

        int totalUsed() {
            return used[0] + used[1] + used[2];
        }

        int areasServed() {
            int n = 0;
            for (int i = 0; i < areas.size(); i++) {
                boolean any = false;
                for (int t = 0; t < 3; t++)
                    if (sel[t] && given[t][i] > 0)
                        any = true;
                if (any)
                    n++;
            }
            return n;
        }
    }

    /**
     * Finds the nearest available volunteer (by road distance, via Dijkstra) with
     * the required skill.
     * The distance shown in the result uses the REAL road distance (OSRM road data)
     * once it has been
     * downloaded by the Route Map page; before that it shows the map-graph
     * estimate.
     */
    static class VolunteerAssigner {
        public String assign(Area area, Iterable<Volunteer> volunteers, Graph map) {
            int src = map.idOf(area.getName());
            if (src < 0)
                return area.getName() + ": area is not on the road map.";
            Graph.Result r = map.dijkstra(src);

            Volunteer best = null;
            double bestDist = Double.POSITIVE_INFINITY;
            boolean skillMatch = false;
            for (Volunteer v : volunteers) {
                if (!v.isAvailable())
                    continue;
                int node = map.idOf(v.getLocation());
                if (node < 0 || Double.isInfinite(r.dist[node]))
                    continue;
                boolean match = v.getSkill().equalsIgnoreCase(area.getNeededSkill());
                // skill match beats distance; distance breaks ties
                if (best == null || (match && !skillMatch) || (match == skillMatch && r.dist[node] < bestDist)) {
                    best = v;
                    bestDist = r.dist[node];
                    skillMatch = match;
                }
            }
            if (best == null)
                return area.getName() + ": no reachable available volunteer.";
            best.assign(area.getName());
            area.setAssignedVolunteer(best.getName());
            double[] pa = GeoRoutes.coordCached(best.getLocation()), pb = GeoRoutes.coordCached(area.getName());
            GeoRoutes.Route rt = (pa == null || pb == null) ? null : GeoRoutes.cached(pa, pb);
            double km = rt != null ? rt.km : bestDist;
            String srcName = rt != null ? rt.source : "estimated";
            return String.format("%s <- %s (%s, %.0f km, %s)%s%n      route: %s", area.getName(), best.getName(),
                    best.getSkill(), km, srcName,
                    skillMatch ? "" : "  [no exact skill match, needed " + area.getNeededSkill() + "]",
                    map.path(r, map.idOf(best.getLocation())));
        }
    }

    /**
     * Undirected weighted graph (distances in km) with Dijkstra's shortest path.
     */
    static class Graph {
        private final ArrayList<String> names = new ArrayList<>();
        private final HashMap<String, Integer> index = new HashMap<>();
        private final ArrayList<ArrayList<double[]>> adj = new ArrayList<>(); // {neighbour, km}

        public static class Result {
            public final double[] dist;
            public final int[] prev;

            Result(double[] d, int[] p) {
                dist = d;
                prev = p;
            }
        }

        public int size() {
            return names.size();
        }

        public boolean hasNode(String name) {
            return index.containsKey(name.toLowerCase());
        }

        public int addNode(String name) {
            String key = name.toLowerCase();
            Integer existing = index.get(key);
            if (existing != null)
                return existing;
            names.add(name);
            adj.add(new ArrayList<>());
            index.put(key, names.size() - 1);
            return names.size() - 1;
        }

        public void addEdge(String a, String b, double km) {
            int i = addNode(a), j = addNode(b);
            adj.get(i).add(new double[] { j, km });
            adj.get(j).add(new double[] { i, km });
        }

        public int idOf(String name) {
            Integer i = index.get(name.toLowerCase());
            return i == null ? -1 : i;
        }

        public String nameOf(int id) {
            return names.get(id);
        }

        /** True when the place is already connected to at least one road. */
        public boolean hasEdges(String name) {
            int i = idOf(name);
            return i >= 0 && !adj.get(i).isEmpty();
        }

        public Result dijkstra(int src) {
            int n = names.size();
            double[] dist = new double[n];
            int[] prev = new int[n];
            Arrays.fill(dist, Double.POSITIVE_INFINITY);
            Arrays.fill(prev, -1);
            dist[src] = 0;
            PriorityQueue<double[]> pq = new PriorityQueue<>(Comparator.comparingDouble(a -> a[1]));
            pq.add(new double[] { src, 0 });
            while (!pq.isEmpty()) {
                double[] cur = pq.poll();
                int u = (int) cur[0];
                if (cur[1] > dist[u])
                    continue;
                for (double[] e : adj.get(u)) {
                    int v = (int) e[0];
                    double nd = dist[u] + e[1];
                    if (nd < dist[v]) {
                        dist[v] = nd;
                        prev[v] = u;
                        pq.add(new double[] { v, nd });
                    }
                }
            }
            return new Result(dist, prev);
        }

        public String path(Result r, int target) {
            ArrayList<String> p = new ArrayList<>();
            for (int v = target; v != -1; v = r.prev[v])
                p.add(names.get(v));
            Collections.reverse(p);
            return String.join(" -> ", p);
        }
    }

    /** A flood-prone district that the network monitors. */
    static class Place {
        final String name, skill;
        final double lat, lon;
        final int population, fallbackSeverity;

        Place(String name, double lat, double lon, int population, int fallbackSeverity, String skill) {
            this.name = name;
            this.lat = lat;
            this.lon = lon;
            this.population = population;
            this.fallbackSeverity = fallbackSeverity;
            this.skill = skill;
        }
    }

    /** Live (or fallback) measurements for one place. */
    static class Reading {
        final Place place;
        boolean live;
        double rainPast = Double.NaN, rainNext = Double.NaN, flow = Double.NaN, baseline = Double.NaN,
                peak = Double.NaN;

        Reading(Place p) {
            place = p;
        }

        private static double clamp(double x) {
            return Math.max(0, Math.min(1, x));
        }

        double flowRatio() {
            return Double.isNaN(flow) || Double.isNaN(baseline) || baseline <= 0 ? Double.NaN : flow / baseline;
        }

        double peakRatio() {
            return Double.isNaN(peak) || Double.isNaN(baseline) || baseline <= 0 ? Double.NaN : peak / baseline;
        }

        String trend() {
            if (Double.isNaN(flow) || Double.isNaN(peak) || flow <= 0)
                return "n/a";
            double r = peak / flow;
            return r > 1.15 ? "rising" : r < 0.85 ? "falling" : "steady";
        }

        /**
         * Flood hazard 0..1 from rainfall (past + coming days) and river discharge vs
         * its own recent normal.
         */
        double hazard() {
            double fallback = (place.fallbackSeverity - 1) / 9.0;
            if (!live)
                return fallback;
            double wRain = 0.4, wFlow = 0.6, sum = 0, w = 0;
            if (!Double.isNaN(rainPast)) {
                double rain = rainPast + 0.5 * (Double.isNaN(rainNext) ? 0 : rainNext);
                sum += wRain * clamp(rain / 150.0);
                w += wRain;
            }
            double fr = flowRatio(), pr = peakRatio();
            if (!Double.isNaN(fr)) {
                double ratio = Math.max(fr, Double.isNaN(pr) ? fr : 0.8 * pr);
                sum += wFlow * clamp((ratio - 1) / 2.0);
                w += wFlow;
            }
            return w == 0 ? fallback : sum / w;
        }
    }

    /**
     * Downloads live data from Open-Meteo (weather forecast + GloFAS river
     * discharge). No API key needed.
     */
    static class LiveFeed {
        static String WEATHER_URL = "https://api.open-meteo.com/v1/forecast";
        static String FLOOD_URL = "https://flood-api.open-meteo.com/v1/flood";

        static final Place[] PLACES = {
                new Place("Sunamganj", 25.0658, 91.3950, 2467968, 9, "MEDICAL"),
                new Place("Sylhet", 24.8949, 91.8687, 3434188, 7, "RESCUE"),
                new Place("Habiganj", 24.3745, 91.4156, 2089001, 6, "LOGISTICS"),
                new Place("Netrokona", 24.8703, 90.7279, 2229642, 6, "RESCUE"),
                new Place("Kurigram", 25.8054, 89.6361, 2069273, 8, "MEDICAL"),
                new Place("Gaibandha", 25.3297, 89.5430, 2379255, 7, "LOGISTICS"),
                new Place("Lalmonirhat", 25.9923, 89.2847, 1284000, 6, "COOKING"),
                new Place("Sirajganj", 24.4534, 89.7006, 3097489, 5, "RESCUE"),
                new Place("Jamalpur", 24.9375, 89.9378, 2292674, 5, "COOKING"),
                new Place("Feni", 23.0159, 91.3976, 1437371, 4, "LOGISTICS")
        };
        /** Volunteer base cities (used for the road graph and the route map). */
        static final Object[][] HUBS = {
                { "Dhaka", 23.8103, 90.4125 }, { "Mymensingh", 24.7471, 90.4203 }, { "Rangpur", 25.7439, 89.2752 },
                { "Cumilla", 23.4608, 91.1809 }, { "Bogura", 24.8465, 89.3730 }
        };

        private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

        /** Offline estimates (used when there is no internet). */
        static ArrayList<Reading> fallback() {
            ArrayList<Reading> out = new ArrayList<>();
            for (Place p : PLACES)
                out.add(new Reading(p));
            return out;
        }

        /**
         * DEMO scenario: simulated monsoon-style flooding. Same order as PLACES.
         * Columns: rain past 3 days (mm), rain next 3 days (mm), river flow vs normal,
         * peak vs today.
         */
        static ArrayList<Reading> demo() {
            double[][] d = {
                    { 190, 80, 3.6, 1.25 }, // Sunamganj
                    { 120, 50, 2.4, 1.20 }, // Sylhet
                    { 70, 30, 1.6, 1.10 }, // Habiganj
                    { 85, 35, 1.9, 1.15 }, // Netrokona
                    { 160, 60, 3.0, 1.20 }, // Kurigram
                    { 95, 40, 2.1, 1.15 }, // Gaibandha
                    { 60, 25, 1.5, 1.05 }, // Lalmonirhat
                    { 35, 15, 1.2, 1.00 }, // Sirajganj
                    { 45, 20, 1.3, 1.05 }, // Jamalpur
                    { 15, 5, 0.9, 0.80 } // Feni
            };
            ArrayList<Reading> out = new ArrayList<>();
            for (int i = 0; i < PLACES.length; i++) {
                Reading r = new Reading(PLACES[i]);
                r.live = true;
                r.rainPast = d[i][0];
                r.rainNext = d[i][1];
                r.baseline = 1000;
                r.flow = 1000 * d[i][2];
                r.peak = r.flow * d[i][3];
                out.add(r);
            }
            return out;
        }

        static ArrayList<Reading> fetchAll() throws InterruptedException {
            ExecutorService ex = Executors.newFixedThreadPool(6);
            ArrayList<Future<Reading>> fs = new ArrayList<>();
            for (Place p : PLACES)
                fs.add(ex.submit(() -> fetchOne(p)));
            ArrayList<Reading> out = new ArrayList<>();
            try {
                for (int i = 0; i < fs.size(); i++) {
                    try {
                        out.add(fs.get(i).get());
                    } catch (java.util.concurrent.ExecutionException e) {
                        out.add(new Reading(PLACES[i]));
                    }
                }
            } finally {
                ex.shutdownNow();
            }
            return out;
        }

        static Reading fetchOne(Place p) {
            Reading r = new Reading(p);
            try { // rainfall: 3 past days + today + 3 coming days
                String json = get(String.format(Locale.ROOT,
                        "%s?latitude=%.4f&longitude=%.4f&daily=precipitation_sum&past_days=3&forecast_days=4&timezone=Asia%%2FDhaka",
                        WEATHER_URL, p.lat, p.lon));
                double[] rain = parse(json, "precipitation_sum");
                if (rain.length >= 4) {
                    int today = rain.length - 4;
                    r.rainPast = sum(rain, 0, today);
                    r.rainNext = sum(rain, today + 1, rain.length - 1);
                }
            } catch (Exception ignored) {
            }
            try { // river discharge: 92 past days (baseline) + today + 6 coming days
                String json = get(String.format(Locale.ROOT,
                        "%s?latitude=%.4f&longitude=%.4f&daily=river_discharge&past_days=92&forecast_days=7",
                        FLOOD_URL, p.lat, p.lon));
                double[] q = parse(json, "river_discharge");
                if (q.length >= 20) {
                    int today = q.length - 7;
                    r.baseline = median(q, 0, today - 1);
                    r.flow = q[today];
                    r.peak = max(q, today, q.length - 1);
                }
            } catch (Exception ignored) {
            }
            r.live = !Double.isNaN(r.rainPast) || !Double.isNaN(r.flow);
            return r;
        }

        private static final HttpClient FAST = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

        /**
         * Same as get() but with short timeouts, used for route / place lookups so the
         * UI never waits long.
         */
        static String getFast(String url) throws Exception {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "FloodVictimRescueReliefNetwork-student-project").GET().build();
            HttpResponse<String> resp = FAST.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200)
                throw new java.io.IOException("HTTP " + resp.statusCode());
            return resp.body();
        }

        static String get(String url) throws Exception {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                    .header("User-Agent", "FloodVictimRescueReliefNetwork-student-project").GET().build();
            HttpResponse<String> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200)
                throw new java.io.IOException("HTTP " + resp.statusCode());
            return resp.body();
        }

        /**
         * Reads a numeric array from the "daily" block, e.g.
         * "precipitation_sum":[1.2,null,3].
         */
        static double[] parse(String json, String key) {
            int d = json.indexOf("\"daily\"");
            if (d < 0)
                return new double[0];
            Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\[").matcher(json);
            if (!m.find(d))
                return new double[0];
            int s = m.end(), e = json.indexOf(']', s);
            if (e < 0)
                return new double[0];
            String body = json.substring(s, e).trim();
            if (body.isEmpty())
                return new double[0];
            String[] parts = body.split(",");
            double[] out = new double[parts.length];
            for (int i = 0; i < parts.length; i++) {
                String t = parts[i].trim();
                try {
                    out[i] = t.equals("null") || t.isEmpty() ? Double.NaN : Double.parseDouble(t);
                } catch (NumberFormatException ex) {
                    out[i] = Double.NaN;
                }
            }
            return out;
        }

        static double sum(double[] a, int from, int to) {
            double s = 0;
            int n = 0;
            for (int i = Math.max(0, from); i <= to && i < a.length; i++)
                if (!Double.isNaN(a[i])) {
                    s += a[i];
                    n++;
                }
            return n == 0 ? Double.NaN : s;
        }

        static double max(double[] a, int from, int to) {
            double m = Double.NaN;
            for (int i = Math.max(0, from); i <= to && i < a.length; i++)
                if (!Double.isNaN(a[i]) && (Double.isNaN(m) || a[i] > m))
                    m = a[i];
            return m;
        }

        static double median(double[] a, int from, int to) {
            ArrayList<Double> v = new ArrayList<>();
            for (int i = Math.max(0, from); i <= to && i < a.length; i++)
                if (!Double.isNaN(a[i]))
                    v.add(a[i]);
            if (v.size() < 10)
                return Double.NaN;
            v.sort(Comparator.naturalOrder());
            return v.get(v.size() / 2);
        }
    }

    /**
     * Tiny dependency-free PDF writer (A4, Helvetica, rectangles, lines, text,
     * simple tables, signature strokes).
     */
    static class PdfDoc {
        static final double W = 595, H = 842, M = 40;
        static final Color NAVY = new Color(0x0A1D31), TEAL = new Color(0x0F8B8D), TXT = new Color(0x16202C),
                MUTED = new Color(0x6B7A8C), RED = new Color(0xD64545), ORANGE = new Color(0xEE9A34),
                GREEN = new Color(0x2FA36B), BLUE = new Color(0x3B82C4), PURPLE = new Color(0x7C5CBF),
                WHITE = Color.WHITE,
                INK = new Color(0x1F3A93);

        private final ArrayList<StringBuilder> pages = new ArrayList<>();
        private StringBuilder cur;
        private final String footerLeft;
        private String[] hCols;
        private double[] hXs;
        double y;
        double fs = 8.5; // table font size

        PdfDoc(String footerLeft) {
            this.footerLeft = footerLeft;
            newPage();
        }

        private static String c(Color col) {
            return String.format(Locale.ROOT, "%.3f %.3f %.3f", col.getRed() / 255.0, col.getGreen() / 255.0,
                    col.getBlue() / 255.0);
        }

        private static String n(double v) {
            return String.format(Locale.ROOT, "%.2f", v);
        }

        private static String esc(String s) {
            StringBuilder b = new StringBuilder();
            for (char ch : s.toCharArray()) {
                if (ch == '(' || ch == ')' || ch == '\\')
                    b.append('\\').append(ch);
                else if (ch < 32 || ch > 126)
                    b.append('?');
                else
                    b.append(ch);
            }
            return b.toString();
        }

        static String cut(String s, int max) {
            return s.length() <= max ? s : s.substring(0, Math.max(1, max - 2)) + "..";
        }

        private static void rect(StringBuilder sb, double x, double yb, double w, double h, Color col) {
            sb.append(c(col)).append(" rg ").append(n(x)).append(' ').append(n(yb)).append(' ').append(n(w)).append(' ')
                    .append(n(h)).append(" re f\n");
        }

        private static void text(StringBuilder sb, double x, double yy, String s, boolean bold, double size,
                Color col) {
            sb.append("BT ").append(c(col)).append(" rg /").append(bold ? "F2" : "F1").append(' ').append(n(size))
                    .append(" Tf ")
                    .append(n(x)).append(' ').append(n(yy)).append(" Td (").append(esc(s)).append(") Tj ET\n");
        }

        void newPage() {
            cur = new StringBuilder();
            pages.add(cur);
            y = H - M;
        }

        void rect(double x, double yb, double w, double h, Color col) {
            rect(cur, x, yb, w, h, col);
        }

        void text(double x, double yy, String s, boolean bold, double size, Color col) {
            text(cur, x, yy, s, bold, size, col);
        }

        void hline(double x1, double x2, double yy, Color col) {
            rect(cur, x1, yy, x2 - x1, 0.6, col);
        }

        void bar(double x, double yb, double w, double h, double frac, Color col) {
            rect(x, yb, w, h, new Color(0xE3E9EF));
            rect(x, yb, Math.max(1, w * Math.max(0, Math.min(1, frac))), h, col);
        }

        /**
         * Draws one connected pen stroke (used for handwritten signatures). Points are
         * in PDF coordinates.
         */
        void polyline(double[][] pts, double width, Color col) {
            if (pts.length < 2)
                return;
            cur.append(c(col)).append(" RG ").append(n(width)).append(" w 1 J 1 j ")
                    .append(n(pts[0][0])).append(' ').append(n(pts[0][1])).append(" m ");
            for (int i = 1; i < pts.length; i++)
                cur.append(n(pts[i][0])).append(' ').append(n(pts[i][1])).append(" l ");
            cur.append("S\n");
        }

        void ensure(double h) {
            if (y - h < M + 24) {
                newPage();
                if (hCols != null)
                    drawHeader();
            }
        }

        void section(String title) {
            hCols = null;
            ensure(110);
            y -= 22;
            rect(M, y - 3, 4, 16, TEAL);
            text(M + 12, y, title, true, 13, NAVY);
            y -= 8;
        }

        void para(String s, double size, Color col, boolean bold) {
            ensure(size + 10);
            y -= size + 5;
            text(M, y, s, bold, size, col);
        }

        void header(String[] cols, double[] xs) {
            hCols = cols;
            hXs = xs;
            ensure(44);
            drawHeader();
        }

        private void drawHeader() {
            y -= 20;
            rect(M, y, W - 2 * M, 20, new Color(0xE8EEF4));
            for (int i = 0; i < hCols.length; i++)
                text(hXs[i], y + 7, hCols[i].toUpperCase(), true, 7.5, MUTED);
        }

        void row(String[] cells, Color[] colors, boolean bold) {
            ensure(24);
            y -= 18;
            for (int i = 0; i < cells.length; i++)
                text(hXs[i], y + 5, cells[i], bold, fs, colors != null && colors[i] != null ? colors[i] : TXT);
            hline(M, W - M, y, new Color(0xE6EBF1));
        }

        byte[] finish() {
            int total = pages.size();
            for (int i = 0; i < total; i++) {
                StringBuilder p = pages.get(i);
                rect(p, M, 38, W - 2 * M, 0.6, new Color(0xD5DCE4));
                text(p, M, 26, footerLeft, false, 8, MUTED);
                text(p, W - M - 48, 26, "Page " + (i + 1) + " of " + total, false, 8, MUTED);
            }
            int objs = 4 + 2 * total;
            int[] off = new int[objs + 1];
            StringBuilder out = new StringBuilder("%PDF-1.4\n");
            StringBuilder kids = new StringBuilder();
            for (int i = 0; i < total; i++)
                kids.append(5 + 2 * i).append(" 0 R ");
            off[1] = out.length();
            out.append("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
            off[2] = out.length();
            out.append("2 0 obj\n<< /Type /Pages /Kids [ ").append(kids).append("] /Count ").append(total)
                    .append(" >>\nendobj\n");
            off[3] = out.length();
            out.append(
                    "3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n");
            off[4] = out.length();
            out.append(
                    "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>\nendobj\n");
            for (int i = 0; i < total; i++) {
                int pg = 5 + 2 * i, ct = 6 + 2 * i;
                String body = pages.get(i).toString();
                off[pg] = out.length();
                out.append(pg).append(
                        " 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ")
                        .append(ct).append(" 0 R >>\nendobj\n");
                off[ct] = out.length();
                out.append(ct).append(" 0 obj\n<< /Length ").append(body.length()).append(" >>\nstream\n").append(body)
                        .append("endstream\nendobj\n");
            }
            int xr = out.length();
            out.append("xref\n0 ").append(objs + 1).append("\n0000000000 65535 f \n");
            for (int i = 1; i <= objs; i++)
                out.append(String.format(Locale.ROOT, "%010d 00000 n \n", off[i]));
            out.append("trailer\n<< /Size ").append(objs + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xr)
                    .append("\n%%EOF\n");
            return out.toString().getBytes(StandardCharsets.ISO_8859_1);
        }
    }

    /** Facade that ties all data structures and algorithms together. */
    static class ReliefNetworkSystem {
        private final ArrayList<Area> areas = new ArrayList<>();
        private final LinkedHashMap<String, Beneficiary> beneficiaries = new LinkedHashMap<>();
        private final ArrayList<Volunteer> volunteers = new ArrayList<>();
        private final ArrayList<ReliefPackage> packages = new ArrayList<>();
        private final Graph map = new Graph();
        private final Resource[] stock = {
                new Resource(ResourceType.FOOD, 0), new Resource(ResourceType.WATER, 0),
                new Resource(ResourceType.MEDICINE, 0)
        };
        private final PriorityCalculator calculator = new PriorityCalculator();
        private final ResourceAllocator allocator = new ResourceAllocator();
        private final VolunteerAssigner assigner = new VolunteerAssigner();
        private int duplicatesBlocked = 0;
        private AllocResult last;
        private boolean demoMode;
        private int[] savedStock;
        private boolean autoMode = true; // resources are planned automatically from live data
        private static final double RESERVE_RATIO = 0.45; // relief reserve = 45% of the estimated need (model
                                                          // assumption)
        private final ArrayList<String> autoLog = new ArrayList<>();

        // ---- history for daily / weekly / monthly reports ----
        private final ArrayList<LogEntry> log = new ArrayList<>();
        private final java.util.HashSet<String> logKeys = new java.util.HashSet<>();
        private final ArrayList<AllocResult> history = new ArrayList<>();
        private File dataFile;
        private boolean quiet; // true while sample data is being rebuilt (no saving)
        private static final DateTimeFormatter TF = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH);

        // ---------- history & persistence ----------
        /**
         * Adds one line to the activity history (same text on the same day is stored
         * only once).
         */
        public void record(String category, String text) {
            String clean = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
            if (!logKeys.add(LocalDate.now() + "|" + category + "|" + clean))
                return;
            log.add(new LogEntry(LocalDateTime.now(), category, clean));
            save();
        }

        public void setDataFile(File f) {
            dataFile = f;
        }

        /**
         * Saves the activity log, all beneficiaries, their signatures and family
         * passwords (hashed).
         */
        public void save() {
            if (dataFile == null || quiet)
                return;
            try {
                ArrayList<String> lines = new ArrayList<>();
                for (LogEntry e : log)
                    lines.add("L\t" + e.time + "\t" + e.category + "\t" + e.text);
                for (Beneficiary b : beneficiaries.values())
                    lines.add("B\t" + b.getName() + "\t" + b.getLocation() + "\t" + b.getFamilyMembers() + "\t"
                            + (b.getSignedAt() == null ? "-" : b.getSignedAt().toString()) + "\t"
                            + encodeStrokes(b.getSignature()) + "\t"
                            + (b.getTypedSign().isEmpty() ? "-" : b.getTypedSign()) + "\t"
                            + (b.hasPassword() ? b.getPasswordHash() : "-"));
                if (dataFile.getParentFile() != null)
                    dataFile.getParentFile().mkdirs();
                java.nio.file.Files.write(dataFile.toPath(), lines, StandardCharsets.UTF_8);
            } catch (Exception ignored) {
            }
        }

        public void load() {
            if (dataFile == null || !dataFile.exists())
                return;
            try {
                log.clear();
                logKeys.clear();
                for (String line : java.nio.file.Files.readAllLines(dataFile.toPath(), StandardCharsets.UTF_8)) {
                    String[] f = line.split("\t", -1);
                    if (f[0].equals("L") && f.length >= 4) {
                        LocalDateTime t = LocalDateTime.parse(f[1]);
                        log.add(new LogEntry(t, f[2], f[3]));
                        logKeys.add(t.toLocalDate() + "|" + f[2] + "|" + f[3]);
                    } else if (f[0].equals("B") && f.length >= 7) {
                        Beneficiary b = new Beneficiary(f[1], f[2], Integer.parseInt(f[3]));
                        if (f.length >= 8 && !f[7].equals("-"))
                            b.setPasswordHash(f[7]);
                        if (!f[4].equals("-")) {
                            b.sign(decodeStrokes(f[5]), f[6].equals("-") ? "" : f[6], LocalDateTime.parse(f[4]));
                            packages.add(new ReliefPackage(b));
                        }
                        beneficiaries.put(b.getId(), b);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        private static boolean in(LocalDateTime t, Period p) {
            return !t.isBefore(p.start());
        }

        // ---------- areas ----------
        public void addArea(Area a) {
            areas.add(a);
            map.addNode(a.getName());
        }

        public boolean removeArea(String name) {
            return areas.removeIf(a -> a.getName().equalsIgnoreCase(name));
        }

        public Area findArea(String name) {
            return areas.stream().filter(a -> a.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        }

        public ArrayList<Area> getAreas() {
            return areas;
        }

        /** Returns areas in descending priority order. */
        public ArrayList<Area> ranked() {
            calculator.calculateAll(areas);
            PriorityQueue<Area> heap = new PriorityQueue<>(
                    Comparator.comparingDouble(Area::getPriority).reversed());
            heap.addAll(areas);
            ArrayList<Area> out = new ArrayList<>();
            while (!heap.isEmpty())
                out.add(heap.remove());
            return out;
        }

        public void printRanking() {
            int rank = 1;
            for (Area a : ranked())
                System.out.printf("  #%d  %s%n", rank++, a);
        }

        public void printSorted(String by) {
            calculator.calculateAll(areas);
            ArrayList<Area> copy = new ArrayList<>(areas);
            Comparator<Area> c;
            switch (by) {
                case "severity":
                    c = Comparator.comparingInt(Area::getSeverity).reversed();
                    break;
                case "affected":
                    c = Comparator.comparingInt(Area::getAffected).reversed();
                    break;
                case "name":
                    c = Comparator.comparing(a -> a.getName().toLowerCase());
                    break;
                default:
                    c = Comparator.comparingDouble(Area::getPriority).reversed();
            }
            copy.sort(c);
            for (Area a : copy)
                System.out.println("  " + a);
        }

        /** Binary search by name (list is sorted by name first). */
        public Area binarySearchArea(String name) {
            ArrayList<Area> copy = new ArrayList<>(areas);
            Comparator<Area> byName = Comparator.comparing(a -> a.getName().toLowerCase());
            copy.sort(byName);
            Area key = new Area(name, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "");
            int i = Collections.binarySearch(copy, key, byName);
            return i < 0 ? null : copy.get(i);
        }

        // ---------- stock & allocation ----------
        public void setStock(ResourceType t, int qty) {
            stock[t.ordinal()].setQuantity(qty);
        }

        public int getStock(ResourceType t) {
            return stock[t.ordinal()].getQuantity();
        }

        public void printStock() {
            for (Resource r : stock)
                System.out.println("  " + r);
        }

        /**
         * Allocates only the selected resource types and remembers the result so the
         * GUI / PDF can show it.
         */
        public AllocResult allocate(ResourceAllocator.Mode mode, boolean[] sel) {
            ArrayList<Area> r = ranked();
            AllocResult res = new AllocResult(mode, sel, r);
            for (ResourceType t : ResourceType.values()) {
                int i = t.ordinal();
                res.before[i] = getStock(t);
                if (!sel[i]) {
                    res.after[i] = res.before[i];
                    continue;
                }
                for (Area a : r)
                    res.need[i] += a.need(t);
                int[] plan = allocator.plan(r, t, getStock(t), mode);
                int used = allocator.apply(r, t, plan);
                stock[i].deduct(used);
                res.given[i] = plan;
                res.used[i] = used;
                res.after[i] = getStock(t);
                System.out.println(
                        "  " + t.label() + " (" + mode + "): used " + used + ", remaining stock " + getStock(t));
                for (int k = 0; k < r.size(); k++)
                    System.out.printf("     %-16s priority %.1f  got %d%n", r.get(k).getName(), r.get(k).getPriority(),
                            plan[k]);
            }
            last = res;
            history.add(res);
            if (history.size() > 300)
                history.remove(0);
            if (res.totalUsed() > 0)
                record("Allocation", res.modeName() + ": food " + fmt(res.used[0]) + ", water " + fmt(res.used[1])
                        + ", medicine " + fmt(res.used[2]) + " units to " + res.areasServed() + " areas");
            return res;
        }

        public void allocate(ResourceAllocator.Mode mode) {
            allocate(mode, new boolean[] { true, true, true });
        }

        public AllocResult getLast() {
            return last;
        }

        public boolean isAuto() {
            return autoMode;
        }

        public void setAuto(boolean on) {
            autoMode = on;
        }

        public ArrayList<String> getAutoLog() {
            return autoLog;
        }

        /**
         * Automatic resource management driven by the live (or demo) readings:
         * 1) stock = reserve sized to the estimated need (never below the normal
         * baseline),
         * 2) balanced greedy allocation of all three resources by priority,
         * 3) nearest suitable volunteer assigned to every area (Dijkstra).
         */
        public AllocResult autoPlan() {
            resetAllocations();
            releaseVolunteers();
            int[] base = { 250000, 500000, 25000 };
            for (ResourceType t : ResourceType.values()) {
                long need = 0;
                for (Area a : areas)
                    need += a.need(t);
                long target = Math.max(base[t.ordinal()], Math.round(RESERVE_RATIO * need));
                setStock(t, (int) Math.min(Integer.MAX_VALUE, target));
            }
            AllocResult res = allocate(ResourceAllocator.Mode.BALANCED, new boolean[] { true, true, true });
            autoLog.clear();
            autoLog.addAll(assignVolunteers());
            return res;
        }

        public void resetAllocations() {
            for (Area a : areas)
                a.clearAllocated();
            last = null;
        }

        /** What-if: non-destructive comparison of both greedy strategies. */
        public void whatIf(ResourceType t, int qty) {
            ArrayList<Area> r = ranked();
            int[] g = allocator.plan(r, t, qty, ResourceAllocator.Mode.GREEDY);
            int[] b = allocator.plan(r, t, qty, ResourceAllocator.Mode.BALANCED);
            System.out.println("  What if only " + qty + " " + t.label().toLowerCase() + " were available?");
            System.out.printf("  %-16s %-9s %-8s %-8s %-9s%n", "Area", "Priority", "Needed", "Greedy", "Balanced");
            int totalNeed = 0;
            for (int i = 0; i < r.size(); i++) {
                Area a = r.get(i);
                totalNeed += a.need(t);
                System.out.printf("  %-16s %-9.1f %-8d %-8d %-9d%n", a.getName(), a.getPriority(), a.need(t), g[i],
                        b[i]);
            }
            System.out.println("  Total need: " + totalNeed
                    + (qty >= totalNeed ? "  (stock covers everything)" : "  (shortfall " + (totalNeed - qty) + ")"));
        }

        // ---------- beneficiaries ----------
        public boolean registerBeneficiary(Beneficiary b) {
            if (beneficiaries.containsKey(b.getId()))
                return false;
            beneficiaries.put(b.getId(), b);
            save();
            return true;
        }

        public Beneficiary findBeneficiary(String name, String area) {
            return beneficiaries.get(Beneficiary.key(name, area));
        }

        /**
         * Family-portal login: registered name + the password the family chose. Returns
         * null when they do not match.
         */
        public Beneficiary authBeneficiary(String name, String password) {
            for (Beneficiary b : beneficiaries.values())
                if (b.getName().equalsIgnoreCase(name.trim()) && b.checkPassword(password))
                    return b;
            return null;
        }

        /**
         * A family creates its own account (or claims one the admin registered
         * earlier).
         * Returns null on success, otherwise an error message to show on the login
         * page.
         */
        public String createFamilyAccount(String name, String area, int members, String password) {
            if (name == null || name.isBlank())
                return "Please enter your full name";
            if (area == null || area.isBlank())
                return "Please choose your area";
            if (password == null || password.length() < 4)
                return "Password must be at least 4 characters";
            Beneficiary b = beneficiaries.get(Beneficiary.key(name, area));
            if (b == null) {
                b = new Beneficiary(name, area, members);
                b.setPassword(password);
                beneficiaries.put(b.getId(), b);
                record("Account", b.getName() + " (" + b.getLocation() + ") created a family account");
                save();
                return null;
            }
            if (b.hasPassword())
                return "An account already exists for this name and area. Please sign in";
            b.setPassword(password);
            record("Account", b.getName() + " (" + b.getLocation() + ") activated their family account");
            save();
            return null;
        }

        public Beneficiary findBeneficiaryByName(String name) {
            String query = name.trim();
            return beneficiaries.values().stream().filter(b -> b.getName().equalsIgnoreCase(query)).findFirst()
                    .orElse(null);
        }

        /** Beneficiaries sorted by name (for display). */
        public ArrayList<Beneficiary> getBeneficiaries() {
            ArrayList<Beneficiary> list = new ArrayList<>(beneficiaries.values());
            list.sort(Comparator.comparing(b -> b.getName().toLowerCase()));
            return list;
        }

        public ArrayList<Volunteer> getVolunteers() {
            return new ArrayList<>(volunteers);
        }

        public int getPackageCount() {
            return packages.size();
        }

        public int getDuplicatesBlocked() {
            return duplicatesBlocked;
        }

        public int[] planFor(java.util.List<Area> ranked, ResourceType t, int qty, ResourceAllocator.Mode m) {
            return allocator.plan(ranked, t, qty, m);
        }

        /**
         * The ONLY way relief is received: the beneficiary signs. A signature (drawn
         * strokes, or a typed name in the
         * console) marks the family as RECEIVED automatically and issues the package.
         * No signature = stays pending.
         * The map lookup also blocks a second relief for the same family.
         */
        public String signRelief(String name, String area, ArrayList<ArrayList<int[]>> strokes, String typed) {
            Beneficiary b = beneficiaries.get(Beneficiary.key(name, area));
            if (b == null)
                return "Rejected: " + name + " (" + area + ") is not registered.";
            if (b.hasReceivedRelief()) {
                duplicatesBlocked++;
                return "DUPLICATE flagged: " + b.getName() + " has already received relief.";
            }
            boolean ink = strokes != null && !strokes.isEmpty(), text = typed != null && !typed.isBlank();
            if (!ink && !text)
                return "Signature required: relief stays pending until " + b.getName() + " signs.";
            b.sign(strokes, typed, LocalDateTime.now());
            ReliefPackage p = new ReliefPackage(b);
            packages.add(p);
            record("Relief", b.getName() + " (" + b.getLocation() + ") signed and received: food " + p.food + ", water "
                    + p.water + ", medicine " + p.medicine);
            save();
            return "Approved: " + p;
        }

        public void printBeneficiaries() {
            ArrayList<Beneficiary> list = new ArrayList<>(beneficiaries.values());
            list.sort(Comparator.comparing(Beneficiary::getName));
            for (Beneficiary b : list)
                System.out.println("  " + b);
        }

        // ---------- volunteers & roads ----------
        public void addVolunteer(Volunteer v) {
            volunteers.add(v);
            map.addNode(v.getLocation());
        }

        public Volunteer findVolunteer(String name) {
            return volunteers.stream().filter(v -> v.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        }

        public void addRoad(String a, String b, double km) {
            map.addEdge(a, b, km);
        }

        public Graph getMap() {
            return map;
        }

        public void printVolunteers() {
            for (Volunteer v : volunteers)
                System.out.println("  " + v);
        }

        public ArrayList<String> assignVolunteers() {
            ArrayList<String> out = new ArrayList<>();
            for (Area a : ranked())
                if (a.getAssignedVolunteer().equals("-")) {
                    String s = assigner.assign(a, volunteers, map);
                    out.add(s);
                    if (s.contains(" <- "))
                        record("Volunteer", s.split("\\R")[0].trim());
                }
            return out;
        }

        public void releaseVolunteers() {
            for (Volunteer v : volunteers)
                v.release();
            for (Area a : areas)
                a.setAssignedVolunteer("-");
        }

        // ---------- demo scenario ----------
        public boolean isDemo() {
            return demoMode;
        }

        /**
         * Simulated monsoon flood for presentations. Clearly marked as DEMO everywhere
         * (GUI badge, report, PDF).
         */
        public void startDemo() {
            if (!demoMode)
                savedStock = new int[] { getStock(ResourceType.FOOD), getStock(ResourceType.WATER),
                        getStock(ResourceType.MEDICINE) };
            demoMode = true;
            resetAllocations();
            releaseVolunteers();
            applyReadings(LiveFeed.demo());
            setStock(ResourceType.FOOD, 1200000);
            setStock(ResourceType.WATER, 2500000);
            setStock(ResourceType.MEDICINE, 180000);
            record("Mode", "DEMO scenario started (simulated data, not real)");
        }

        public void endDemo() {
            if (!demoMode)
                return;
            demoMode = false;
            resetAllocations();
            releaseVolunteers();
            if (savedStock != null) {
                setStock(ResourceType.FOOD, savedStock[0]);
                setStock(ResourceType.WATER, savedStock[1]);
                setStock(ResourceType.MEDICINE, savedStock[2]);
                savedStock = null;
            }
            record("Mode", "DEMO scenario ended, back to live data");
        }

        public String sourceLabel() {
            return demoMode ? "DEMO scenario (simulated data)" : "Live data: Open-Meteo";
        }

        // ---------- text report ----------
        public String buildReport(Period p) {
            StringBuilder sb = new StringBuilder("=== " + APP_NAME.toUpperCase() + ": " + p.label().toUpperCase()
                    + " RELIEF REPORT ===\nPeriod: " + p.range()
                    + "\nData source: " + sourceLabel() + "\n\n-- Area-wise status --\n");
            for (Area a : ranked()) {
                sb.append(String.format("%-16s priority %.1f  volunteer: %s  [%s]%n", a.getName(), a.getPriority(),
                        a.getAssignedVolunteer(), a.liveSummary()));
                for (ResourceType t : ResourceType.values())
                    sb.append(String.format("    %-14s required %-5d allocated %-5d still needed %d%n",
                            t.label(), a.required(t), a.allocated(t), a.need(t)));
            }
            sb.append("\n-- Resource-wise remaining stock --\n");
            for (Resource r : stock)
                sb.append("  ").append(r).append('\n');

            int runs = 0;
            AllocResult run = null;
            for (AllocResult r : history)
                if (in(r.when, p)) {
                    runs++;
                    run = r;
                }
            sb.append("\n-- Supply allocation in this period --\n  Allocation runs: ").append(runs).append('\n');
            if (run != null) {
                sb.append("  Latest: ").append(run.title()).append('\n');
                for (ResourceType t : ResourceType.values())
                    if (run.sel[t.ordinal()])
                        sb.append("  ").append(t.label()).append(": allocated ").append(fmt(run.used[t.ordinal()]))
                                .append(" of ")
                                .append(fmt(run.before[t.ordinal()])).append(" in stock, remaining ")
                                .append(fmt(run.after[t.ordinal()])).append('\n');
            }

            sb.append("\n-- Volunteers --\n");
            for (Volunteer v : volunteers)
                sb.append("  ").append(v).append('\n');

            int fam = 0, food = 0, water = 0, med = 0;
            StringBuilder list = new StringBuilder();
            for (ReliefPackage pk : packages)
                if (in(pk.time, p)) {
                    fam++;
                    food += pk.food;
                    water += pk.water;
                    med += pk.medicine;
                    list.append("  ").append(pk.time.format(TF)).append("  ").append(pk).append("  [signed]\n");
                }
            sb.append("\n-- Relief received (signed) in this period --\n  Families: ").append(fam).append("  food ")
                    .append(food)
                    .append("  water ").append(water).append("  medicine ").append(med).append('\n').append(list);
            sb.append("\n-- Waiting for signature (pending) --\n");
            int pending = 0;
            for (Beneficiary b : getBeneficiaries())
                if (!b.hasReceivedRelief()) {
                    pending++;
                    sb.append("  ").append(b.getName()).append(" (").append(b.getLocation()).append("), family ")
                            .append(b.getFamilyMembers()).append('\n');
                }
            if (pending == 0)
                sb.append("  none\n");
            sb.append("  Duplicate requests blocked: ").append(duplicatesBlocked).append('\n');

            sb.append("\n-- Activity log in this period --\n");
            int n = 0;
            for (LogEntry e : log)
                if (in(e.time, p)) {
                    n++;
                    sb.append("  ").append(e.time.format(TF)).append("  [").append(e.category).append("] ")
                            .append(e.text).append('\n');
                }
            if (n == 0)
                sb.append("  no activity recorded\n");
            return sb.toString();
        }

        public String saveReport(Period p) throws IOException {
            File dir = new File("reports");
            dir.mkdirs();
            File f = new File(dir, "report_" + p.label().toLowerCase() + ".txt");
            try (PrintWriter pw = new PrintWriter(f)) {
                pw.print(buildReport(p));
            }
            return f.getPath();
        }

        public String savePdf(File f, Period p) throws IOException {
            if (f.getParentFile() != null)
                f.getParentFile().mkdirs();
            java.nio.file.Files.write(f.toPath(), buildPdf(p));
            return f.getPath();
        }

        private static String lvl(double p) {
            return p >= 60 ? "Critical" : p >= 40 ? "High" : "Moderate";
        }

        private static Color lvlColor(double p) {
            return p >= 60 ? PdfDoc.RED : p >= 40 ? PdfDoc.ORANGE : PdfDoc.GREEN;
        }

        /**
         * Draws a handwritten signature (or the typed name) inside the box x, yb, w, h
         * of the PDF page.
         */
        private static void pdfSignature(PdfDoc d, ArrayList<ArrayList<int[]>> strokes, String typed, double x,
                double yb, double w, double h) {
            if (strokes != null && !strokes.isEmpty()) {
                int[] b = sigBounds(strokes);
                double bw = Math.max(1, b[2] - b[0]), bh = Math.max(1, b[3] - b[1]);
                double s = Math.min(w / bw, h / bh);
                double ox = x + (w - bw * s) / 2, oy = yb + (h - bh * s) / 2;
                for (ArrayList<int[]> st : strokes) {
                    ArrayList<double[]> pts = new ArrayList<>();
                    for (int[] pt : st)
                        pts.add(new double[] { ox + (pt[0] - b[0]) * s, oy + (b[3] - pt[1]) * s });
                    if (pts.size() == 1)
                        pts.add(new double[] { pts.get(0)[0] + 0.3, pts.get(0)[1] });
                    d.polyline(pts.toArray(new double[0][]), 1.1, PdfDoc.INK);
                }
            } else if (typed != null && !typed.isEmpty()) {
                d.text(x, yb + h / 2 - 3, PdfDoc.cut(typed, 22), true, 9, PdfDoc.INK);
            }
        }

        /**
         * Professional multi-page PDF for one period: summary, ranking, supply,
         * allocation, areas, volunteers, signed relief, log.
         */
        public byte[] buildPdf(Period p) {
            final double W = PdfDoc.W, H = PdfDoc.H, M = PdfDoc.M;
            PdfDoc d = new PdfDoc(APP_NAME + "  |  " + p.label().toLowerCase() + " report  |  " + sourceLabel());
            ArrayList<Area> ranked = ranked();
            long affected = 0;
            for (Area a : ranked)
                affected += a.getAffected();
            String now = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) + "  "
                    + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));

            ArrayList<ReliefPackage> signed = new ArrayList<>();
            int pFood = 0, pWater = 0, pMed = 0;
            for (ReliefPackage pk : packages)
                if (in(pk.time, p)) {
                    signed.add(pk);
                    pFood += pk.food;
                    pWater += pk.water;
                    pMed += pk.medicine;
                }
            ArrayList<Beneficiary> pending = new ArrayList<>();
            for (Beneficiary b : getBeneficiaries())
                if (!b.hasReceivedRelief())
                    pending.add(b);
            int free = 0, busy = 0;
            for (Volunteer v : volunteers) {
                if (v.isAvailable())
                    free++;
                else
                    busy++;
            }

            // ---- title band ----
            d.rect(0, H - 90, W, 90, PdfDoc.NAVY);
            d.rect(0, H - 94, W, 4, PdfDoc.TEAL);
            d.text(M, H - 42, APP_NAME, true, 15, PdfDoc.WHITE);
            d.text(M, H - 64, p.label() + " Flood Relief Report", false, 12, new Color(0x8FB3C7));
            d.text(W - 210, H - 32, "Generated: " + now, false, 9, PdfDoc.WHITE);
            d.text(W - 210, H - 47, "Period: " + p.range(), true, 9, PdfDoc.WHITE);
            d.text(W - 210, H - 62, sourceLabel(), true, 9, demoMode ? new Color(0xFFB84D) : new Color(0x5FD39A));
            d.y = H - 112;

            // ---- KPI boxes ----
            String[][] k = { { "Areas monitored", "" + ranked.size() }, { "People affected", fmt(affected) },
                    { "Most urgent", ranked.isEmpty() ? "-" : ranked.get(0).getName() },
                    { "Families signed", "" + signed.size() } };
            Color[] kc = { PdfDoc.BLUE, PdfDoc.RED, PdfDoc.ORANGE, PdfDoc.TEAL };
            for (int i = 0; i < 4; i++) {
                double x = M + i * 130;
                d.rect(x, d.y - 50, 120, 50, new Color(0xF1F5F9));
                d.rect(x, d.y - 50, 3, 50, kc[i]);
                d.text(x + 12, d.y - 18, k[i][0].toUpperCase(), true, 7, PdfDoc.MUTED);
                d.text(x + 12, d.y - 39, PdfDoc.cut(k[i][1], 14), true, 14, PdfDoc.TXT);
            }
            d.y -= 60;
            d.para(demoMode
                    ? "DEMO scenario: simulated rainfall and river values for presentation. This is not real flood data."
                    : "Affected people are model estimates from Open-Meteo rainfall and GloFAS river data, not official counts.",
                    8, PdfDoc.MUTED, false);

            // ---- 1. priority ranking ----
            d.section("1. Priority ranking (max-heap order)");
            d.header(new String[] { "#", "Area", "Affected", "Sev.", "Priority score", "Level", "Volunteer" },
                    new double[] { M, M + 22, M + 112, M + 178, M + 212, M + 322, M + 382 });
            int rank = 1;
            for (Area a : ranked) {
                Color lc = lvlColor(a.getPriority());
                d.row(new String[] { "" + rank++, a.getName(), fmt(a.getAffected()), "" + a.getSeverity(), "",
                        lvl(a.getPriority()), PdfDoc.cut(a.getAssignedVolunteer(), 20) },
                        new Color[] { null, null, null, null, null, lc, null }, false);
                d.bar(M + 212, d.y + 5, 62, 6, a.getPriority() / 100.0, lc);
                d.text(M + 280, d.y + 4, String.format(Locale.ROOT, "%.1f", a.getPriority()), true, 8.5, lc);
            }

            // ---- 2. supply: food, water, medicine ----
            d.section("2. Supply status: food, water and medicine");
            d.header(new String[] { "Resource", "In stock", "Remaining need", "Coverage" },
                    new double[] { M, M + 120, M + 215, M + 330 });
            for (ResourceType t : ResourceType.values()) {
                long need = 0;
                for (Area a : ranked)
                    need += a.need(t);
                int st = getStock(t);
                double cov = need == 0 ? 1 : Math.min(1.0, (double) st / need);
                Color cc = cov >= 1 ? PdfDoc.GREEN : cov >= 0.5 ? PdfDoc.ORANGE : PdfDoc.RED;
                d.row(new String[] { t.label(), fmt(st), fmt(need), "" }, null, false);
                d.bar(M + 330, d.y + 5, 110, 6, cov, cc);
                d.text(M + 448, d.y + 4, Math.round(cov * 100) + "%", true, 8.5, cc);
            }

            // ---- 3. allocation in the period ----
            d.section("3. Resource allocation in this period: where and how much");
            int runs = 0;
            AllocResult run = null;
            for (AllocResult r : history)
                if (in(r.when, p)) {
                    runs++;
                    run = r;
                }
            if (run == null) {
                d.para("No allocation was run in this period.", 9, PdfDoc.MUTED, false);
            } else {
                d.para("Allocation runs in this period: " + runs + "   |   latest run shown below", 9, PdfDoc.TXT,
                        true);
                d.para(run.title(), 8.5, PdfDoc.MUTED, false);
                for (ResourceType t : ResourceType.values()) {
                    int i = t.ordinal();
                    if (!run.sel[i])
                        continue;
                    long pct = run.need[i] == 0 ? 100 : Math.round(100.0 * run.used[i] / run.need[i]);
                    d.para(t.label() + ": allocated " + fmt(run.used[i]) + " of " + fmt(run.before[i])
                            + " in stock, remaining "
                            + fmt(run.after[i]) + ". Covers " + pct + "% of total need (" + fmt(run.need[i]) + ").",
                            8.5, PdfDoc.TXT, false);
                }
                d.y -= 4;
                d.header(new String[] { "Area", "Priority", "Food packets", "Water bottles", "Medicine kits" },
                        new double[] { M, M + 130, M + 205, M + 305, M + 405 });
                for (int i = 0; i < run.areas.size(); i++) {
                    double pr = run.prio.get(i);
                    String[] cells = new String[5];
                    cells[0] = run.areas.get(i);
                    cells[1] = String.format(Locale.ROOT, "%.1f", pr);
                    Color[] cols = new Color[5];
                    cols[1] = lvlColor(pr);
                    for (int t = 0; t < 3; t++) {
                        int v = run.cell(t, i);
                        cells[2 + t] = v < 0 ? "-" : v == 0 ? "0" : "+" + fmt(v);
                        cols[2 + t] = v > 0 ? PdfDoc.GREEN : PdfDoc.MUTED;
                    }
                    d.row(cells, cols, false);
                }
                String[] tot = new String[5];
                tot[0] = "TOTAL";
                tot[1] = "";
                for (int t = 0; t < 3; t++)
                    tot[2 + t] = run.sel[t] ? fmt(run.used[t]) : "-";
                d.row(tot, null, true);
            }

            // ---- 4. area needs ----
            d.section("4. Area-wise needs");
            d.fs = 7.5;
            d.header(new String[] { "Area", "Food: req / given / short", "Water: req / given / short",
                    "Medicine: req / given / short" }, new double[] { M, M + 100, M + 235, M + 370 });
            for (Area a : ranked) {
                String[] cells = new String[4];
                cells[0] = a.getName();
                for (ResourceType t : ResourceType.values())
                    cells[1 + t.ordinal()] = fmt(a.required(t)) + " / " + fmt(a.allocated(t)) + " / " + fmt(a.need(t));
                d.row(cells, null, false);
            }
            d.fs = 8.5;

            // ---- 5. volunteers ----
            d.section("5. Volunteers");
            d.para("Total: " + (free + busy) + "    |    Available: " + free + "    |    Assigned: " + busy, 9,
                    PdfDoc.TXT, true);
            d.y -= 4;
            d.header(new String[] { "Name", "ID", "Base", "Skill", "Status" },
                    new double[] { M, M + 90, M + 140, M + 260, M + 350 });
            for (Volunteer v : volunteers) {
                d.row(new String[] { v.getName(), v.getId(), v.getLocation(), v.getSkill(),
                        v.isAvailable() ? "Available" : "Assigned to " + v.getAssignedArea() },
                        new Color[] { null, null, null, null, v.isAvailable() ? PdfDoc.GREEN : PdfDoc.BLUE }, false);
            }

            // ---- 6. relief received (signed) ----
            d.section("6. Relief received by families (signed)");
            d.para("Families signed: " + signed.size() + "   |   Food " + fmt(pFood) + "   |   Water " + fmt(pWater)
                    + "   |   Medicine " + fmt(pMed)
                    + "   |   Duplicates blocked: " + duplicatesBlocked, 9, PdfDoc.TXT, true);
            if (signed.isEmpty()) {
                d.para("No family signed for relief in this period.", 9, PdfDoc.MUTED, false);
            } else {
                d.y -= 4;
                double[] xs = { M, M + 108, M + 195, M + 255, M + 292, M + 330, M + 372 };
                d.header(new String[] { "Beneficiary", "Area", "Signed at", "Food", "Water", "Medicine", "Signature" },
                        xs);
                for (ReliefPackage r : signed) {
                    d.ensure(34);
                    d.y -= 30;
                    d.text(xs[0], d.y + 11, PdfDoc.cut(r.beneficiaryName, 22), false, 8.5, PdfDoc.TXT);
                    d.text(xs[1], d.y + 11, PdfDoc.cut(r.area, 18), false, 8.5, PdfDoc.TXT);
                    d.text(xs[2], d.y + 11, r.time.format(TF), false, 8, PdfDoc.MUTED);
                    d.text(xs[3], d.y + 11, "" + r.food, false, 8.5, PdfDoc.TXT);
                    d.text(xs[4], d.y + 11, "" + r.water, false, 8.5, PdfDoc.TXT);
                    d.text(xs[5], d.y + 11, "" + r.medicine, false, 8.5, PdfDoc.TXT);
                    pdfSignature(d, r.signature, r.typed, xs[6], d.y + 3, 110, 24);
                    d.hline(M, W - M, d.y, new Color(0xE6EBF1));
                }
            }

            d.para("Waiting for signature (relief pending): " + pending.size() + " families", 9, PdfDoc.TXT, true);
            if (!pending.isEmpty()) {
                d.y -= 4;
                d.header(new String[] { "Name", "Area", "Family", "Status" },
                        new double[] { M, M + 170, M + 320, M + 380 });
                int shown = 0;
                for (Beneficiary b : pending) {
                    if (shown++ >= 30) {
                        d.para("... and " + (pending.size() - 30) + " more", 8.5, PdfDoc.MUTED, false);
                        break;
                    }
                    d.row(new String[] { PdfDoc.cut(b.getName(), 30), PdfDoc.cut(b.getLocation(), 24),
                            "" + b.getFamilyMembers(), "Pending" },
                            new Color[] { null, null, null, PdfDoc.ORANGE }, false);
                }
            }

            // ---- 7. activity log ----
            d.section("7. Activity log in this period");
            ArrayList<LogEntry> entries = new ArrayList<>();
            for (LogEntry e : log)
                if (in(e.time, p))
                    entries.add(e);
            if (entries.isEmpty()) {
                d.para("No activity recorded in this period.", 9, PdfDoc.MUTED, false);
            } else {
                d.fs = 7.5;
                d.header(new String[] { "Time", "Type", "Details" }, new double[] { M, M + 78, M + 130 });
                int from = Math.max(0, entries.size() - 45);
                if (from > 0)
                    d.para("Showing the latest 45 of " + entries.size() + " entries", 8, PdfDoc.MUTED, false);
                for (int i = from; i < entries.size(); i++) {
                    LogEntry e = entries.get(i);
                    d.row(new String[] { e.time.format(TF), e.category, PdfDoc.cut(e.text, 100) }, null, false);
                }
                d.fs = 8.5;
            }
            return d.finish();
        }

        // ---------- region setup & live data ----------
        private static double haversine(double la1, double lo1, double la2, double lo2) {
            double dLa = Math.toRadians(la2 - la1), dLo = Math.toRadians(lo2 - lo1);
            double a = Math.sin(dLa / 2) * Math.sin(dLa / 2)
                    + Math.cos(Math.toRadians(la1)) * Math.cos(Math.toRadians(la2)) * Math.sin(dLo / 2)
                            * Math.sin(dLo / 2);
            return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        }

        /**
         * Builds the monitored region: places, road graph (from coordinates),
         * volunteers, stock and sample families.
         */
        public void setupRegion() {
            quiet = true;
            areas.clear();
            packages.clear();
            duplicatesBlocked = 0;
            beneficiaries.clear();
            volunteers.clear();
            last = null;
            demoMode = false;
            savedStock = null;
            ArrayList<String> names = new ArrayList<>();
            ArrayList<double[]> pos = new ArrayList<>();
            for (Place p : LiveFeed.PLACES) {
                names.add(p.name);
                pos.add(new double[] { p.lat, p.lon });
            }
            for (Object[] h : LiveFeed.HUBS) {
                names.add((String) h[0]);
                pos.add(new double[] { (Double) h[1], (Double) h[2] });
            }
            for (String nm : names)
                map.addNode(nm);
            int n = names.size();
            java.util.HashSet<String> done = new java.util.HashSet<>();
            for (int i = 0; i < n; i++) {
                final int from = i;
                Integer[] order = new Integer[n];
                for (int k = 0; k < n; k++)
                    order[k] = k;
                java.util.Arrays.sort(order, Comparator.comparingDouble(
                        j -> haversine(pos.get(from)[0], pos.get(from)[1], pos.get(j)[0], pos.get(j)[1])));
                for (int k = 1; k <= 3 && k < n; k++) {
                    int j = order[k];
                    String key = Math.min(i, j) + "-" + Math.max(i, j);
                    if (!done.add(key))
                        continue;
                    map.addEdge(names.get(i), names.get(j),
                            Math.round(1.35 * haversine(pos.get(i)[0], pos.get(i)[1], pos.get(j)[0], pos.get(j)[1])));
                }
            }
            for (int guard = 0; guard < n; guard++) { // make sure every place can be reached
                Graph.Result r = map.dijkstra(map.idOf(names.get(0)));
                int bad = -1;
                for (int i = 0; i < n && bad < 0; i++)
                    if (Double.isInfinite(r.dist[map.idOf(names.get(i))]))
                        bad = i;
                if (bad < 0)
                    break;
                int best = -1;
                double bd = Double.POSITIVE_INFINITY;
                for (int j = 0; j < n; j++) {
                    if (Double.isInfinite(r.dist[map.idOf(names.get(j))]))
                        continue;
                    double dd = haversine(pos.get(bad)[0], pos.get(bad)[1], pos.get(j)[0], pos.get(j)[1]);
                    if (dd < bd) {
                        bd = dd;
                        best = j;
                    }
                }
                map.addEdge(names.get(bad), names.get(best), Math.round(1.35 * bd));
            }
            String[][] vols = { { "Rahim", "Sylhet", "MEDICAL" }, { "Karim", "Mymensingh", "RESCUE" },
                    { "Salma", "Rangpur", "LOGISTICS" },
                    { "Nusrat", "Dhaka", "COOKING" }, { "Tanvir", "Cumilla", "RESCUE" },
                    { "Imran", "Dhaka", "MEDICAL" },
                    { "Farhana", "Mymensingh", "LOGISTICS" }, { "Sohel", "Bogura", "COOKING" } };
            for (int i = 0; i < vols.length; i++)
                addVolunteer(new Volunteer(vols[i][0], "V" + (i + 1), vols[i][1], vols[i][2]));
            setStock(ResourceType.FOOD, 250000);
            setStock(ResourceType.WATER, 500000);
            setStock(ResourceType.MEDICINE, 25000);
            registerBeneficiary(new Beneficiary("Abdul Hamid", "Sunamganj", 5));
            registerBeneficiary(new Beneficiary("Rokeya Begum", "Kurigram", 4));
            registerBeneficiary(new Beneficiary("Jamal Uddin", "Netrokona", 6));
            registerBeneficiary(new Beneficiary("Salma Khatun", "Sirajganj", 3));
            registerBeneficiary(new Beneficiary("Kamal Hossain", "Feni", 7));
            applyReadings(LiveFeed.fallback());
            quiet = false;
            load(); // restores saved signatures, family accounts, registered families and the
                    // activity history
        }

        /**
         * Turns readings (live or fallback) into area numbers: severity, estimated
         * affected people and needs.
         */
        public void applyReadings(java.util.List<Reading> readings) {
            for (Reading r : readings) {
                Place p = r.place;
                double h = r.hazard();
                int severity = (int) Math.max(1, Math.min(10, Math.round(1 + 9 * h)));
                int affected = (int) Math.round(p.population * 0.35 * Math.pow(h, 1.5)); // model estimate
                int vulnerable = (int) Math.round(affected * 0.28); // assumed share (children, elderly)
                int food = affected, water = affected * 2, med = affected / 10;
                Area a = findArea(p.name);
                if (a == null) {
                    a = new Area(p.name, p.population, affected, severity, vulnerable, food, 0, water, 0, med, 0,
                            p.skill);
                    addArea(a);
                }
                // local stock already on hand is tied to the district size, so small floods
                // leave no shortage
                a.setNumbers(affected, severity, vulnerable, food, water, med, p.population / 50, p.population / 25,
                        p.population / 500);
                a.setLiveInfo(r.rainPast, r.rainNext, r.flowRatio(), r.trend(), r.live);
            }
        }

        // ---------- demo data (console) ----------
        public void loadSampleData() {
            quiet = true;
            areas.clear();
            packages.clear();
            duplicatesBlocked = 0;
            beneficiaries.clear();
            last = null;
            addArea(new Area("Sunamganj Sadar", 12000, 9000, 9, 2500, 9000, 1500, 18000, 4000, 900, 100, "MEDICAL"));
            addArea(new Area("Companiganj", 8000, 5200, 7, 1200, 5200, 2500, 10400, 6000, 520, 300, "RESCUE"));
            addArea(new Area("Kurigram Sadar", 10000, 6500, 8, 1800, 6500, 1000, 13000, 3000, 650, 50, "LOGISTICS"));
            addArea(new Area("Sirajganj", 9000, 3000, 5, 600, 3000, 2000, 6000, 4500, 300, 200, "COOKING"));
            addArea(new Area("Feni Sadar", 7000, 2000, 4, 400, 2000, 1800, 4000, 3500, 200, 150, "RESCUE"));

            String[][] roads = {
                    { "Sylhet Town", "Companiganj", "35" }, { "Sylhet Town", "Sunamganj Sadar", "62" },
                    { "Companiganj", "Sunamganj Sadar", "40" }, { "Sylhet Town", "Moulvibazar", "50" },
                    { "Moulvibazar", "Feni Sadar", "190" }, { "Dhaka", "Moulvibazar", "190" },
                    { "Dhaka", "Feni Sadar", "160" }, { "Dhaka", "Sirajganj", "130" },
                    { "Bogura", "Sirajganj", "70" }, { "Bogura", "Kurigram Sadar", "180" },
                    { "Dhaka", "Bogura", "200" }, { "Sirajganj", "Kurigram Sadar", "150" }
            };
            for (String[] r : roads)
                addRoad(r[0], r[1], Double.parseDouble(r[2]));

            volunteers.clear();
            addVolunteer(new Volunteer("Rahim", "V1", "Sylhet Town", "MEDICAL"));
            addVolunteer(new Volunteer("Karim", "V2", "Moulvibazar", "RESCUE"));
            addVolunteer(new Volunteer("Salma", "V3", "Bogura", "LOGISTICS"));
            addVolunteer(new Volunteer("Nusrat", "V4", "Dhaka", "COOKING"));
            addVolunteer(new Volunteer("Tanvir", "V5", "Dhaka", "RESCUE"));

            setStock(ResourceType.FOOD, 12000);
            setStock(ResourceType.WATER, 20000);
            setStock(ResourceType.MEDICINE, 1200);

            registerBeneficiary(new Beneficiary("Abdul Hamid", "Sunamganj Sadar", 5));
            registerBeneficiary(new Beneficiary("Rokeya Begum", "Kurigram Sadar", 4));
            registerBeneficiary(new Beneficiary("Jamal Uddin", "Companiganj", 6));
            registerBeneficiary(new Beneficiary("Salma Khatun", "Sirajganj", 3));
            registerBeneficiary(new Beneficiary("Kamal Hossain", "Feni Sadar", 7));
            quiet = false;
            load();
        }
    }

    static class ConsoleApp {
        private static final Scanner in = new Scanner(System.in);
        private static final ReliefNetworkSystem sys = new ReliefNetworkSystem();

        static void run() {
            System.out.println("=== " + APP_NAME + ": Intelligent Flood Relief Allocation & Resource Management ===");
            sys.setDataFile(new File("data", "floodaid_console.dat"));
            sys.loadSampleData();
            System.out.println("(Sample data loaded. Use menu 1 to reload it any time.)");
            boolean run = true;
            while (run) {
                menu();
                switch (readInt("Choose: ")) {
                    case 1:
                        sys.loadSampleData();
                        System.out.println("Sample data reloaded.");
                        break;
                    case 2:
                        addArea();
                        break;
                    case 3:
                        System.out.println("Areas in priority-queue order:");
                        sys.printRanking();
                        break;
                    case 4:
                        sortAreas();
                        break;
                    case 5:
                        stockMenu();
                        break;
                    case 6:
                        allocate();
                        break;
                    case 7:
                        registerBeneficiary();
                        break;
                    case 8:
                        signForRelief();
                        break;
                    case 9:
                        addVolunteer();
                        break;
                    case 10:
                        System.out.println("Volunteer assignment (Dijkstra):");
                        for (String l : sys.assignVolunteers())
                            System.out.println("  " + l);
                        break;
                    case 11:
                        whatIf();
                        break;
                    case 12:
                        search();
                        break;
                    case 13:
                        addRoad();
                        break;
                    case 14:
                        showAll();
                        break;
                    case 15:
                        report();
                        break;
                    case 16:
                        sys.releaseVolunteers();
                        System.out.println("All volunteers released.");
                        break;
                    case 17:
                        liveConsole();
                        break;
                    case 18:
                        demoConsole();
                        break;
                    case 0:
                        run = false;
                        break;
                    default:
                        System.out.println("Invalid choice.");
                }
            }
            System.out.println("Goodbye!");
        }

        private static void menu() {
            System.out.println("\n---------------- MENU ----------------");
            System.out.println(" 1 Load sample data        9 Add volunteer");
            System.out.println(" 2 Add affected area      10 Assign volunteers");
            System.out.println(" 3 Show priority ranking  11 What-if simulation");
            System.out.println(" 4 Sort areas             12 Search");
            System.out.println(" 5 Resource stock         13 Add road (graph edge)");
            System.out.println(" 6 Allocate resources     14 Show areas/beneficiaries/volunteers");
            System.out.println(" 7 Register beneficiary   15 Report: daily/weekly/monthly (txt + PDF)");
            System.out.println(" 8 Beneficiary signs      16 Release volunteers");
            System.out.println("17 Fetch LIVE flood data (Open-Meteo)");
            System.out.println("18 DEMO flood scenario (simulated monsoon flood)");
            System.out.println(" 0 Exit");
        }

        private static String readLine(String p) {
            System.out.print(p);
            return in.hasNextLine() ? in.nextLine().trim() : "";
        }

        private static int readInt(String p) {
            while (true) {
                if (!in.hasNextLine() && System.in != null) {
                    return 0;
                }
                try {
                    return Integer.parseInt(readLine(p));
                } catch (NumberFormatException e) {
                    System.out.println("Please enter a number.");
                }
            }
        }

        private static ResourceType readType() {
            int c = readInt("Resource (1=Food 2=Water 3=Medicine): ");
            return c == 2 ? ResourceType.WATER : c == 3 ? ResourceType.MEDICINE : ResourceType.FOOD;
        }

        private static void addArea() {
            String name = readLine("Area name: ");
            if (name.isEmpty() || sys.findArea(name) != null) {
                System.out.println("Invalid or duplicate name.");
                return;
            }
            int pop = readInt("Population: "), aff = readInt("Affected people: "), sev = readInt("Severity (1-10): ");
            int vul = readInt("Vulnerable people (elderly/children): ");
            int fr = readInt("Food required: "), fh = readInt("Food available: ");
            int wr = readInt("Water required: "), wh = readInt("Water available: ");
            int mr = readInt("Medicine required: "), mh = readInt("Medicine available: ");
            String skill = readLine("Needed volunteer skill (MEDICAL/RESCUE/LOGISTICS/COOKING): ").toUpperCase();
            sys.addArea(new Area(name, pop, aff, Math.max(1, Math.min(10, sev)), vul, fr, fh, wr, wh, mr, mh, skill));
            System.out.println("Area added. Use menu 13 to connect it to roads.");
        }

        private static void sortAreas() {
            String by = readLine("Sort by (priority/severity/affected/name): ").toLowerCase();
            sys.printSorted(by);
        }

        private static void stockMenu() {
            sys.printStock();
            if (readLine("Change a stock level? (y/n): ").equalsIgnoreCase("y")) {
                ResourceType t = readType();
                sys.setStock(t, readInt("New quantity: "));
                sys.record("Stock", t.label() + " stock set manually to " + fmt(sys.getStock(t)));
                sys.printStock();
            }
        }

        private static void allocate() {
            int m = readInt("Mode (1=Greedy by priority, 2=Balanced greedy): ");
            int w = readInt("Resource (0=All 1=Food 2=Water 3=Medicine): ");
            boolean[] sel = new boolean[3];
            for (int i = 0; i < 3; i++)
                sel[i] = (w < 1 || w > 3) || w == i + 1;
            AllocResult r = sys.allocate(m == 2 ? ResourceAllocator.Mode.BALANCED : ResourceAllocator.Mode.GREEDY, sel);
            System.out.println(
                    "  " + r.title() + "  ->  " + fmt(r.totalUsed()) + " units to " + r.areasServed() + " areas");
        }

        private static void registerBeneficiary() {
            String name = readLine("Name: "), area = readLine("Area: ");
            int fam = readInt("Family members: ");
            if (sys.findArea(area) == null) {
                System.out.println("Unknown area.");
                return;
            }
            System.out.println(sys.registerBeneficiary(new Beneficiary(name, sys.findArea(area).getName(), fam))
                    ? "Registered (relief status: pending until the family signs)."
                    : "This person is already registered in that area.");
        }

        /**
         * Console version of the signature box: the beneficiary types their full name
         * as the signature.
         */
        private static void signForRelief() {
            String name = readLine("Beneficiary name: "), area = readLine("Area: ");
            String sign = readLine(
                    "Beneficiary signs by typing full name (leave blank = no signature, stays pending): ");
            System.out.println("  " + sys.signRelief(name, area, null, sign));
        }

        private static void addVolunteer() {
            String name = readLine("Name: "), id = readLine("ID: "), loc = readLine("Base location: ");
            String skill = readLine("Skill (MEDICAL/RESCUE/LOGISTICS/COOKING): ").toUpperCase();
            sys.addVolunteer(new Volunteer(name, id, loc, skill));
            System.out.println("Volunteer added. Use menu 13 to connect '" + loc + "' to the road map if it is new.");
        }

        private static void whatIf() {
            ResourceType t = readType();
            sys.whatIf(t, readInt("Hypothetical available quantity: "));
        }

        private static void search() {
            int c = readInt("Search 1=Area (binary search) 2=Beneficiary (by name) 3=Volunteer (linear): ");
            String q = readLine("Name: ");
            Object r = c == 1 ? sys.binarySearchArea(q) : c == 2 ? sys.findBeneficiaryByName(q) : sys.findVolunteer(q);
            System.out.println(r == null ? "  Not found." : "  Found: " + r);
        }

        private static void addRoad() {
            String a = readLine("From: "), b = readLine("To: ");
            int km = readInt("Distance (km): ");
            sys.addRoad(a, b, km);
            System.out.println("Road added.");
        }

        private static void showAll() {
            System.out.println("Areas:");
            sys.printRanking();
            System.out.println("Beneficiaries:");
            sys.printBeneficiaries();
            System.out.println("Volunteers:");
            sys.printVolunteers();
        }

        private static void liveConsole() {
            sys.setupRegion();
            try {
                ArrayList<Reading> rs = LiveFeed.fetchAll();
                sys.applyReadings(rs);
                if (sys.isAuto())
                    sys.autoPlan();
                int ok = 0;
                for (Reading r : rs)
                    if (r.live)
                        ok++;
                System.out.println("Live data for " + ok + " of " + rs.size() + " districts.");
                sys.printRanking();
            } catch (Exception e) {
                System.out.println("Could not fetch live data: " + e.getMessage());
            }
        }

        private static void demoConsole() {
            sys.setupRegion();
            sys.startDemo();
            if (sys.isAuto()) {
                sys.autoPlan();
                System.out.println("AUTO: stock set from estimated need, resources allocated, volunteers assigned.");
            }
            System.out.println(
                    "DEMO scenario loaded (simulated monsoon flood, NOT real data). Stock raised for the demo.");
            sys.printRanking();
        }

        private static void report() {
            int c = readInt("Report period (1=Daily 2=Weekly 3=Monthly): ");
            Period p = c == 2 ? Period.WEEKLY : c == 3 ? Period.MONTHLY : Period.DAILY;
            System.out.println(sys.buildReport(p));
            try {
                System.out.println("Saved to " + sys.saveReport(p));
                System.out.println("PDF saved to "
                        + sys.savePdf(new File("reports", "report_" + p.label().toLowerCase() + ".pdf"), p));
            } catch (IOException e) {
                System.out.println("Could not save report: " + e.getMessage());
            }
        }
    }

    /** Elegant Swing dashboard. All DSA logic lives in ReliefNetworkSystem. */
    static class GuiMain extends JFrame {
        // ---------- theme ----------
        static final Color SIDE_TOP = new Color(0x0A1D31), SIDE_BOT = new Color(0x0D3B4F),
                ACCENT = new Color(0x0F8B8D), BG = new Color(0xF4F7FA), CARD = Color.WHITE, LINE = new Color(0xE6EBF1),
                ROW_LINE = new Color(0xEEF1F5), HOVER = new Color(0xF3F8FA), SEL = new Color(0xDFF1F2),
                TEXT = new Color(0x16202C), MUTED = new Color(0x6B7A8C),
                RED = new Color(0xD64545), ORANGE = new Color(0xEE9A34), GREEN = new Color(0x2FA36B),
                BLUE = new Color(0x3B82C4),
                PURPLE = new Color(0x7C5CBF), INK = new Color(0x1F3A93);
        static final Color[] PALETTE = { ACCENT, BLUE, ORANGE, RED, new Color(0x8E6BBF), new Color(0x9AA7B5) };
        static final Color[] NAV_COLORS = { new Color(0x3FD0D4), new Color(0xFF8A80), new Color(0xFFC857),
                new Color(0xB39DDB), new Color(0x6FE3A8), new Color(0xFF9FD0), new Color(0x7FB8F5) };
        static final String FONT = "Segoe UI";
        static final Font BASE = new Font(FONT, Font.PLAIN, 13), BOLD = new Font(FONT, Font.BOLD, 13),
                SMALL = new Font(FONT, Font.PLAIN, 12), SMALL_BOLD = new Font(FONT, Font.BOLD, 12);

        static String compact(long n) {
            if (n >= 1_000_000)
                return String.format(Locale.ROOT, "%.2fM", n / 1e6);
            if (n >= 100_000)
                return String.format(Locale.ROOT, "%.0fK", n / 1e3);
            return String.format("%,d", n);
        }

        static Color alpha(Color c, int a) {
            return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
        }

        static Color levelColor(double p) {
            return p >= 60 ? RED : p >= 40 ? ORANGE : GREEN;
        }

        static String level(double p) {
            return p >= 60 ? "Critical" : p >= 40 ? "High" : "Moderate";
        }

        static String html(String s) {
            return s.replace("&", "&amp;").replace("<", "&lt;");
        }

        static double wavePhase = 0; // advanced by a timer: drives all animated waves

        static Color mixC(Color a, Color b, double f) {
            f = Math.max(0, Math.min(1, f));
            return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * f),
                    (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * f),
                    (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * f));
        }

        /** Soft glowing colour blob (radial gradient fading to transparent). */
        static void orb(Graphics2D g, double x, double y, double r, Color c, int a) {
            g.setPaint(
                    new RadialGradientPaint(new java.awt.geom.Point2D.Double(x, y), (float) r, new float[] { 0f, 1f },
                            new Color[] { alpha(c, a), alpha(c, 0) }));
            g.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
        }

        /** Layered animated water waves filling the area from baseY down to bottom. */
        static void waves(Graphics2D g, int x0, int w, int bottom, int baseY, double phase, Color[] cols,
                double ampScale) {
            for (int k = 0; k < cols.length; k++) {
                Path2D p = new Path2D.Double();
                p.moveTo(x0, bottom);
                double amp = (7 + k * 3) * ampScale, len = 80 + k * 45, off = baseY + k * 9;
                for (int x = 0; x <= w; x += 4)
                    p.lineTo(x0 + x,
                            off + amp * Math.sin(x / len * 2 * Math.PI * 0.35 + phase * (1 + 0.35 * k) + k * 1.7));
                p.lineTo(x0 + w, bottom);
                p.closePath();
                g.setColor(cols[k]);
                g.fill(p);
            }
        }

        static Graphics2D aa(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            return g2;
        }

        /** Draws a signature scaled to fit the box x, y, w, h. */
        static void drawSig(Graphics2D g, List<ArrayList<int[]>> strokes, double x, double y, double w, double h,
                Color c, float width) {
            if (strokes == null || strokes.isEmpty())
                return;
            int[] b = sigBounds(strokes);
            double bw = Math.max(1, b[2] - b[0]), bh = Math.max(1, b[3] - b[1]);
            double s = Math.min(w / bw, h / bh);
            double ox = x + (w - bw * s) / 2 - b[0] * s, oy = y + (h - bh * s) / 2 - b[1] * s;
            g.setColor(c);
            g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (ArrayList<int[]> st : strokes) {
                Path2D path = new Path2D.Double();
                for (int i = 0; i < st.size(); i++) {
                    double px = ox + st.get(i)[0] * s, py = oy + st.get(i)[1] * s;
                    if (i == 0)
                        path.moveTo(px, py);
                    else
                        path.lineTo(px, py);
                }
                if (st.size() == 1)
                    path.lineTo(ox + st.get(0)[0] * s + 0.1, oy + st.get(0)[1] * s);
                g.draw(path);
            }
        }

        private final ReliefNetworkSystem sys;
        private final Runnable onLogout;
        private RouteMapPage routeMap; // interactive Bangladesh route map page
        private int currentPage = 0;
        private javax.swing.Timer liveTimer, waveTimer;
        private final CardLayout pages = new CardLayout();
        private final JPanel pageHost = new JPanel(pages);
        private final ArrayList<NavButton> navButtons = new ArrayList<>();
        private final ArrayList<String> pageNames = new ArrayList<>();
        private final Toast toast = new Toast();
        private final ArrayList<Chip> liveChips = new ArrayList<>();
        private final ArrayList<Btn> refreshBtns = new ArrayList<>(); // "Live data" buttons
        private final ArrayList<Btn> demoBtns = new ArrayList<>(); // "Demo scenario" buttons
        private boolean fetching;
        private JPanel sideBar;
        private final WelcomeBanner banner = new WelcomeBanner();
        private final ArrayList<JComponent> animated = new ArrayList<>(); // components repainted by the animation timer

        private final DefaultTableModel areaModel = model("Rank", "Area", "Affected", "Severity", "Rain past / next 3d",
                "River vs normal", "Priority", "Level", "Volunteer");
        private final DefaultTableModel resultModel = model("Area", "Priority", "Food packets", "Water bottles",
                "Medicine kits");
        private final DefaultTableModel whatIfModel = model("Area", "Priority", "Needed", "Greedy", "Balanced");
        private final DefaultTableModel benModel = model("Name", "Area", "Family", "Account", "Signature",
                "Relief status");
        private final DefaultTableModel volModel = model("Name", "Base", "Skill", "Status", "Road distance",
                "Network path");
        private final StyledTable areaTable = new StyledTable(areaModel, "No affected areas yet");
        private final StyledTable benTable = new StyledTable(benModel, "No beneficiaries registered yet");

        private final Combo<String> benArea = new Combo<>();
        private final Combo<Period> periodBox = new Combo<>(Period.values());
        private final Input foodF = new Input(8, ""), waterF = new Input(8, ""), medF = new Input(8, "");
        private final JTextArea routes = mono(), reportOut = mono();
        private final JLabel kAreas = big(), kAffected = big(), kTop = big(), kVol = big(), kPkg = big();
        private final PriorityChart chart = new PriorityChart();
        private final DonutChart donut = new DonutChart();
        private final CoverageBars coverage = new CoverageBars();
        private final AllocSummary allocSummary = new AllocSummary();
        private final AreaDetail areaDetail = new AreaDetail();
        private final JCheckBox autoBox = new JCheckBox("Automatic from live data", true);

        public GuiMain(ReliefNetworkSystem sys, Runnable onLogout) {
            super(APP_NAME + " | Intelligent Flood Relief Allocation & Resource Management");
            this.sys = sys;
            this.onLogout = onLogout;
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            Rectangle scr = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            setSize(Math.min(1300, scr.width), Math.min(840, scr.height)); // always fits the screen
            setMinimumSize(new Dimension(Math.min(1100, scr.width), Math.min(700, scr.height)));
            setLocationRelativeTo(null);
            setContentPane(new BgPanel());
            setGlassPane(toast);
            toast.setVisible(true);

            sideBar = sidebar();
            add(sideBar, BorderLayout.WEST);
            pageHost.setOpaque(false);
            addPage("Dashboard", "Live overview of the flood situation and relief stock", dashboardPage());
            addPage("Affected Areas", "Areas ranked by urgency using a priority queue", areasPage());
            addPage("Resources", "Stock, greedy allocation and what-if simulation", resourcesPage());
            addPage("Beneficiaries",
                    "Families create their own account and sign: signed = Received, no signature = Pending",
                    beneficiariesPage());
            addPage("Volunteers", "Assign the nearest suitable volunteer with Dijkstra", volunteersPage());
            routeMap = new RouteMapPage(sys, this::say, this::refreshAll);
            addPage("Route Map", "Volunteer routes on an interactive Bangladesh map with automatic road distances",
                    routeMap);
            addPage("Reports", "Daily, weekly and monthly PDF reports with volunteers, supply and signed relief",
                    reportsPage());
            add(pageHost, BorderLayout.CENTER);

            autoRun();
            refreshAll();
            show(0);
            syncModeButtons();
            if (sys.isDemo())
                setLiveStatus("DEMO scenario | simulated", PURPLE);
            else {
                setLiveStatus("Connecting...", BLUE);
                refreshLive();
            }
            liveTimer = new javax.swing.Timer(15 * 60 * 1000, e -> refreshLive());
            liveTimer.start();
            waveTimer = new javax.swing.Timer(50, e -> { // animation (only the visible parts are repainted)
                wavePhase += 0.1;
                sideBar.repaint();
                if (currentPage == 0) {
                    banner.repaint();
                    for (JComponent k : animated)
                        k.repaint();
                }
                for (Chip ch : liveChips)
                    if (ch.isShowing())
                        ch.repaint();
            });
            waveTimer.start();
        }

        @Override
        public void dispose() {
            if (liveTimer != null)
                liveTimer.stop();
            if (waveTimer != null)
                waveTimer.stop();
            super.dispose();
        }

        // ================= pages =================
        private JPanel dashboardPage() {
            JPanel kpis = new JPanel(new GridLayout(1, 5, 14, 0));
            kpis.setOpaque(false);
            kTop.setFont(new Font(FONT, Font.BOLD, 13));
            KpiCard kc1 = new KpiCard("Areas", kAreas, 1, BLUE);
            KpiCard kc2 = new KpiCard("People affected", kAffected, 3, RED);
            KpiCard kc3 = new KpiCard("Most urgent", kTop, 6, ORANGE);
            KpiCard kc4 = new KpiCard("Volunteers free", kVol, 4, GREEN);
            KpiCard kc5 = new KpiCard("Relief received", kPkg, 2, ACCENT);
            link(kc1, () -> show(1));
            link(kc2, () -> show(1));
            link(kc4, () -> show(4));
            link(kc5, () -> show(3));
            link(kc3, () -> {
                ArrayList<Area> r = sys.ranked();
                if (!r.isEmpty())
                    openArea(r.get(0));
            });
            kpis.add(kc1);
            kpis.add(kc2);
            kpis.add(kc3);
            kpis.add(kc4);
            kpis.add(kc5);
            animated.addAll(Arrays.asList(kc1, kc2, kc3, kc4, kc5));

            chart.onPick = i -> {
                Area a = chart.at(i);
                if (a != null)
                    openArea(a);
            };
            Card chartCard = new Card(new BorderLayout(0, 12));
            chartCard.add(heading("Priority ranking", "Highest score is processed first. Click a row for details"),
                    BorderLayout.NORTH);
            chartCard.add(scroll(chart), BorderLayout.CENTER);

            Card donutCard = new Card(new BorderLayout(0, 10));
            donutCard.add(heading("People affected", "Share by area"), BorderLayout.NORTH);
            donutCard.add(donut, BorderLayout.CENTER);
            donutCard.setPreferredSize(new Dimension(0, 250));

            Card covCard = new Card(new BorderLayout(0, 10));
            covCard.add(heading("Stock coverage", "Available stock vs remaining need"), BorderLayout.NORTH);
            covCard.add(coverage, BorderLayout.CENTER);

            JPanel right = new JPanel(new BorderLayout(0, 14));
            right.setOpaque(false);
            right.setPreferredSize(new Dimension(370, 0));
            right.add(donutCard, BorderLayout.NORTH);
            right.add(covCard, BorderLayout.CENTER);

            JPanel body = new JPanel(new BorderLayout(14, 14));
            body.setOpaque(false);
            JPanel north = new JPanel(new BorderLayout(0, 14));
            north.setOpaque(false);
            north.add(banner, BorderLayout.NORTH);
            north.add(kpis, BorderLayout.CENTER);
            body.add(north, BorderLayout.NORTH);
            body.add(chartCard, BorderLayout.CENTER);
            body.add(right, BorderLayout.EAST);
            return body;
        }

        private JPanel areasPage() {
            Input search = new Input(18, "Search area...");
            search.getDocument().addDocumentListener(new DocumentListener() {
                void apply() {
                    @SuppressWarnings("unchecked")
                    TableRowSorter<DefaultTableModel> rs = (TableRowSorter<DefaultTableModel>) areaTable.getRowSorter();
                    String q = search.getText().trim();
                    rs.setRowFilter(q.isEmpty() ? null : RowFilter.regexFilter("(?i)" + Pattern.quote(q), 1));
                }

                public void insertUpdate(DocumentEvent e) {
                    apply();
                }

                public void removeUpdate(DocumentEvent e) {
                    apply();
                }

                public void changedUpdate(DocumentEvent e) {
                    apply();
                }
            });
            Btn add = new Btn("+  Add area", ACCENT), remove = new Btn("Remove selected", RED, true);
            add.addActionListener(e -> addAreaDialog());
            remove.addActionListener(e -> {
                int r = areaTable.getSelectedRow();
                if (r < 0) {
                    say("Select an area row first", ORANGE);
                    return;
                }
                String name = (String) areaModel.getValueAt(areaTable.convertRowIndexToModel(r), 1);
                if (areaDetail.area() != null && areaDetail.area().getName().equalsIgnoreCase(name))
                    areaDetail.setArea(null);
                sys.removeArea(name);
                refreshAll();
                say("Removed " + name, GREEN);
            });

            areaTable.getColumnModel().getColumn(6).setCellRenderer(new PriorityBarRenderer());
            areaTable.getColumnModel().getColumn(7).setCellRenderer(new PillRenderer());
            widths(areaTable, 50, 120, 90, 80, 150, 120, 150, 110, 100);
            areaTable.getSelectionModel().addListSelectionListener(e -> {
                if (e.getValueIsAdjusting())
                    return;
                int r = areaTable.getSelectedRow();
                if (r >= 0)
                    areaDetail.setArea(
                            sys.findArea((String) areaModel.getValueAt(areaTable.convertRowIndexToModel(r), 1)));
            });

            JPanel right = toolbar(remove, add);
            JPanel bar = new JPanel(new BorderLayout());
            bar.setOpaque(false);
            bar.add(search, BorderLayout.WEST);
            bar.add(right, BorderLayout.EAST);
            Card c = new Card(new BorderLayout(0, 14));
            c.add(bar, BorderLayout.NORTH);
            c.add(scroll(areaTable), BorderLayout.CENTER);
            c.add(muted(
                    "Click a row for details. Data: Open-Meteo (forecast + GloFAS river discharge). Affected people are model estimates."),
                    BorderLayout.SOUTH);

            Card detail = new Card(new BorderLayout());
            detail.setPreferredSize(new Dimension(0, 196));
            detail.add(areaDetail, BorderLayout.CENTER);

            JPanel body = new JPanel(new BorderLayout(0, 14));
            body.setOpaque(false);
            body.add(c, BorderLayout.CENTER);
            body.add(detail, BorderLayout.SOUTH);
            return body;
        }

        private JPanel resourcesPage() {
            Btn setStock = new Btn("Update stock", NAVY_BTN());
            setStock.addActionListener(e -> {
                try {
                    sys.setStock(ResourceType.FOOD, Integer.parseInt(foodF.getText().trim()));
                    sys.setStock(ResourceType.WATER, Integer.parseInt(waterF.getText().trim()));
                    sys.setStock(ResourceType.MEDICINE, Integer.parseInt(medF.getText().trim()));
                    sys.record("Stock",
                            "Stock updated manually: food " + fmt(sys.getStock(ResourceType.FOOD)) + ", water "
                                    + fmt(sys.getStock(ResourceType.WATER)) + ", medicine "
                                    + fmt(sys.getStock(ResourceType.MEDICINE)));
                    refreshAll();
                    say("Stock updated", GREEN);
                } catch (NumberFormatException ex) {
                    say("Enter whole numbers for stock", RED);
                }
            });
            Combo<String> what = new Combo<>(
                    new String[] { "All resources", "Food packets", "Water bottles", "Medicine kits" });
            Combo<String> mode = new Combo<>(
                    new String[] { "Greedy (most urgent first)", "Balanced greedy (50% first)" });
            Btn allocate = new Btn("Allocate now", ACCENT), reset = new Btn("Clear allocations", RED, true);
            allocate.addActionListener(e -> {
                int k = what.getSelectedIndex();
                boolean[] sel = new boolean[3];
                for (int i = 0; i < 3; i++)
                    sel[i] = (k == 0 || k == i + 1);
                ResourceAllocator.Mode m = mode.getSelectedIndex() == 1 ? ResourceAllocator.Mode.BALANCED
                        : ResourceAllocator.Mode.GREEDY;
                AllocResult[] box = new AllocResult[1];
                capture(() -> box[0] = sys.allocate(m, sel));
                AllocResult res = box[0];
                refreshAll();
                if (res.totalUsed() == 0)
                    say("Nothing allocated: no stock left or no remaining need for " + what.getSelectedItem(), ORANGE);
                else
                    say("Allocated " + what.getSelectedItem().toString().toLowerCase() + " ("
                            + (m == ResourceAllocator.Mode.GREEDY ? "greedy" : "balanced")
                            + "): " + compact(res.totalUsed()) + " units to " + res.areasServed() + " areas", GREEN);
            });
            reset.addActionListener(e -> {
                sys.resetAllocations();
                refreshAll();
                say("Allocations cleared. Re-enter stock if needed", ORANGE);
            });

            Card top = new Card(new BorderLayout(0, 8));
            top.add(heading("Relief stock and smart allocation",
                    "Automatic mode sizes the stock from live need (45% reserve), allocates by priority and assigns volunteers after every refresh"),
                    BorderLayout.NORTH);
            autoBox.setOpaque(false);
            autoBox.setFont(BOLD);
            autoBox.setForeground(ACCENT);
            autoBox.setFocusPainted(false);
            autoBox.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            Runnable applyAuto = () -> {
                boolean m = !autoBox.isSelected();
                foodF.setEnabled(m);
                waterF.setEnabled(m);
                medF.setEnabled(m);
                setStock.setEnabled(m);
            };
            autoBox.addActionListener(e -> {
                sys.setAuto(autoBox.isSelected());
                if (autoBox.isSelected())
                    autoRun();
                applyAuto.run();
                refreshAll();
                say(autoBox.isSelected() ? "Automatic mode ON: stock, allocation and volunteers follow the live data"
                        : "Manual mode: set stock and allocate yourself", autoBox.isSelected() ? GREEN : ORANGE);
            });
            applyAuto.run();
            JPanel rows = new JPanel(new GridLayout(2, 1, 0, 4));
            rows.setOpaque(false);
            rows.add(formRow(label("Food"), foodF, label("Water"), waterF, label("Medicine"), medF, setStock, autoBox));
            rows.add(formRow(label("Allocate"), what, label("Mode"), mode, allocate, reset));
            top.add(rows, BorderLayout.CENTER);

            Card resultCard = new Card(new BorderLayout(0, 10));
            JPanel rtop = new JPanel(new BorderLayout(0, 8));
            rtop.setOpaque(false);
            rtop.add(heading("Allocation result", "Which resource went where, and how much"), BorderLayout.NORTH);
            rtop.add(allocSummary, BorderLayout.CENTER);
            resultCard.add(rtop, BorderLayout.NORTH);
            StyledTable rt = new StyledTable(resultModel, "Nothing allocated yet. Press Allocate now");
            rt.getColumnModel().getColumn(1).setCellRenderer(new PriorityTextRenderer());
            AllocCellRenderer ar = new AllocCellRenderer();
            for (int c = 2; c <= 4; c++)
                rt.getColumnModel().getColumn(c).setCellRenderer(ar);
            widths(rt, 130, 70, 95, 95, 95);
            resultCard.add(scroll(rt), BorderLayout.CENTER);

            Combo<ResourceType> type = new Combo<>(ResourceType.values());
            Input qty = new Input(6, "Qty");
            qty.setText("500");
            Btn run = new Btn("Simulate", ACCENT);
            StyledTable wt = new StyledTable(whatIfModel, "Run a simulation to compare strategies");
            run.addActionListener(e -> {
                try {
                    int q = Integer.parseInt(qty.getText().trim());
                    ResourceType t = (ResourceType) type.getSelectedItem();
                    ArrayList<Area> r = sys.ranked();
                    int[] g = sys.planFor(r, t, q, ResourceAllocator.Mode.GREEDY),
                            b = sys.planFor(r, t, q, ResourceAllocator.Mode.BALANCED);
                    whatIfModel.setRowCount(0);
                    int need = 0;
                    for (int i = 0; i < r.size(); i++) {
                        need += r.get(i).need(t);
                        whatIfModel.addRow(new Object[] { r.get(i).getName(), r.get(i).getPriority(), r.get(i).need(t),
                                g[i], b[i] });
                    }
                    say(q + " " + t.label().toLowerCase() + " vs need " + need
                            + (q >= need ? ": fully covered" : ": shortfall " + (need - q)), GREEN);
                } catch (NumberFormatException ex) {
                    say("Enter a whole number quantity", RED);
                }
            });
            Card whatCard = new Card(new BorderLayout(0, 10));
            JPanel wtop = new JPanel(new BorderLayout(0, 6));
            wtop.setOpaque(false);
            wtop.add(heading("What-if simulation", "How should limited stock be shared?"), BorderLayout.NORTH);
            wtop.add(formRow(label("What if only"), qty, type, run), BorderLayout.CENTER);
            whatCard.add(wtop, BorderLayout.NORTH);
            wt.getColumnModel().getColumn(1).setCellRenderer(new PriorityTextRenderer());
            widths(wt, 140, 80, 75, 75, 90);
            whatCard.add(scroll(wt), BorderLayout.CENTER);

            JPanel bottom = new JPanel(new GridLayout(1, 2, 14, 0));
            bottom.setOpaque(false);
            bottom.add(resultCard);
            bottom.add(whatCard);
            JPanel body = new JPanel(new BorderLayout(0, 14));
            body.setOpaque(false);
            body.add(top, BorderLayout.NORTH);
            body.add(bottom, BorderLayout.CENTER);
            return body;
        }

        private JPanel beneficiariesPage() {
            Input name = new Input(16, "Full name"), fam = new Input(4, "4");
            fam.setText("4");
            Btn reg = new Btn("Register", ACCENT);
            reg.addActionListener(e -> {
                try {
                    if (name.getText().isBlank() || benArea.getSelectedItem() == null) {
                        say("Enter a name and choose an area", ORANGE);
                        return;
                    }
                    Beneficiary nb = new Beneficiary(name.getText(), (String) benArea.getSelectedItem(),
                            Integer.parseInt(fam.getText().trim()));
                    boolean ok = sys.registerBeneficiary(nb);
                    if (ok)
                        name.setText("");
                    refreshAll();
                    say(ok ? nb.getName() + " registered. The family can now create its own password on the login page"
                            : "Already registered in that area", ok ? GREEN : ORANGE);
                } catch (NumberFormatException ex) {
                    say("Family members must be a number", RED);
                }
            });
            Card form = new Card(new BorderLayout(0, 8));
            form.add(
                    heading("Register a beneficiary",
                            "Name and area identify a family. The family creates its own password on the login page"),
                    BorderLayout.NORTH);
            form.add(formRow(label("Name"), name, label("Area"), benArea, label("Family members"), fam, reg),
                    BorderLayout.CENTER);

            // Only the family can sign (in the family portal). The admin sees the result
            // but cannot mark Received / Pending.
            benTable.getColumnModel().getColumn(4).setCellRenderer(new SignatureRenderer());
            benTable.getColumnModel().getColumn(5).setCellRenderer(new PillRenderer());
            ((TableRowSorter<?>) benTable.getRowSorter()).setSortable(4, false);
            widths(benTable, 190, 150, 70, 110, 190, 120);

            Card list = new Card(new BorderLayout(0, 14));
            list.add(muted(
                    "Families create their own account, log in, and sign. Relief becomes Received automatically. Admin cannot mark Received or Pending."),
                    BorderLayout.NORTH);
            list.add(scroll(benTable), BorderLayout.CENTER);

            JPanel body = new JPanel(new BorderLayout(0, 14));
            body.setOpaque(false);
            body.add(form, BorderLayout.NORTH);
            body.add(list, BorderLayout.CENTER);
            return body;
        }

        private JPanel volunteersPage() {
            Input name = new Input(12, "Volunteer name"), base = new Input(12, "Base location");
            Combo<String> skill = new Combo<>(new String[] { "MEDICAL", "RESCUE", "LOGISTICS", "COOKING" });
            Btn add = new Btn("Add volunteer", ACCENT);
            add.addActionListener(e -> {
                if (name.getText().isBlank() || base.getText().isBlank()) {
                    say("Enter name and base location", ORANGE);
                    return;
                }
                sys.addVolunteer(new Volunteer(name.getText().trim(), "V" + (sys.getVolunteers().size() + 1),
                        base.getText().trim(), (String) skill.getSelectedItem()));
                sys.record("Volunteer",
                        "New volunteer adminadded: " + name.getText().trim() + " (" + skill.getSelectedItem()
                                + ", base " + base.getText().trim() + ")");
                String newBase = base.getText().trim();
                name.setText("");
                base.setText("");
                autoConnect(newBase);
                refreshAll();
                say("Volunteer added. Roads from " + newBase + " are found automatically", GREEN);
            });
            Input from = new Input(12, "From place"), to = new Input(12, "To place");
            Btn road = new Btn("Find + add road", NAVY_BTN());
            road.addActionListener(e -> {
                String a = from.getText().trim(), b = to.getText().trim();
                if (a.isEmpty() || b.isEmpty()) {
                    say("Enter both places", ORANGE);
                    return;
                }
                autoRoad(a, b);
            });
            Card form = new Card(new BorderLayout(0, 6));
            Btn showMap = new Btn("Show on map", BLUE);
            showMap.addActionListener(e -> show(5));
            JPanel headRow = new JPanel(new BorderLayout());
            headRow.setOpaque(false);
            headRow.add(heading("Volunteers and road map",
                    "Type only the places: road distance and routes are found automatically (OSRM / OpenStreetMap)"),
                    BorderLayout.WEST);
            headRow.add(showMap, BorderLayout.EAST);
            form.add(headRow, BorderLayout.NORTH);
            JPanel rows = new JPanel(new GridLayout(2, 1, 0, 4));
            rows.setOpaque(false);
            rows.add(formRow(label("Volunteer"), name, label("Base"), base, label("Skill"), skill, add));
            rows.add(formRow(label("Road"), from, label("to"), to, road));
            form.add(rows, BorderLayout.CENTER);

            Btn assign = new Btn("Assign volunteers", ACCENT), release = new Btn("Release all", RED, true);
            routes.setForeground(MUTED);
            routes.setText(
                    "Press \"Assign volunteers\" to see the nearest suitable\nvolunteer and the shortest route for every area.");
            assign.addActionListener(e -> {
                StringBuilder sb = new StringBuilder();
                for (String l : sys.assignVolunteers())
                    sb.append(l).append("\n\n");
                routes.setForeground(TEXT);
                routes.setText(sb.length() == 0 ? "All areas already have a volunteer." : sb.toString());
                routes.setCaretPosition(0);
                refreshAll();
                say("Volunteers assigned using Dijkstra", GREEN);
            });
            release.addActionListener(e -> {
                sys.releaseVolunteers();
                routes.setForeground(MUTED);
                routes.setText("All volunteers released.");
                refreshAll();
                say("All volunteers released", ORANGE);
            });

            StyledTable vt = new StyledTable(volModel, "No volunteers yet");
            vt.getColumnModel().getColumn(3).setCellRenderer(new PillRenderer());
            widths(vt, 80, 110, 100, 150, 120, 260);
            Card list = new Card(new BorderLayout(0, 14));
            list.add(toolbar(assign, release), BorderLayout.NORTH);
            list.add(scroll(vt), BorderLayout.CENTER);
            Card route = new Card(new BorderLayout(0, 10));
            route.add(heading("Assignments and routes", "Volunteer-to-area path and automatic road distance"),
                    BorderLayout.NORTH);
            route.add(scroll(routes), BorderLayout.CENTER);
            JSplitPane mid = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, list, route);
            mid.setOpaque(false);
            mid.setBorder(BorderFactory.createEmptyBorder());
            mid.setContinuousLayout(true);
            mid.setOneTouchExpandable(true);
            mid.setResizeWeight(0.56);
            mid.setDividerSize(10);

            JPanel body = new JPanel(new BorderLayout(0, 14));
            body.setOpaque(false);
            body.add(form, BorderLayout.NORTH);
            body.add(mid, BorderLayout.CENTER);
            return body;
        }

        private JPanel reportsPage() {
            Btn pdf = new Btn("Download PDF", RED);
            Btn gen = new Btn("Preview report", ACCENT), save = new Btn("Save .txt", NAVY_BTN(), true);
            reportOut.setForeground(MUTED);
            reportOut.setText("1) Choose a period: Daily = today, Weekly = last 7 days, Monthly = last 30 days.\n"
                    + "2) Press \"Download PDF\" for the full report (volunteers, food/water/medicine supply,\n"
                    + "   allocation, signed relief with signatures, pending families, activity log),\n"
                    + "   or \"Preview report\" to read it here.");
            gen.addActionListener(e -> {
                Period p = (Period) periodBox.getSelectedItem();
                reportOut.setForeground(TEXT);
                reportOut.setText(sys.buildReport(p));
                reportOut.setCaretPosition(0);
                say(p.label() + " report generated", GREEN);
            });
            save.addActionListener(e -> {
                Period p = (Period) periodBox.getSelectedItem();
                try {
                    reportOut.setForeground(TEXT);
                    reportOut.setText(sys.buildReport(p));
                    say("Saved to " + sys.saveReport(p), GREEN);
                } catch (IOException ex) {
                    say("Could not save: " + ex.getMessage(), RED);
                }
            });
            pdf.addActionListener(e -> {
                Period p = (Period) periodBox.getSelectedItem();
                JFileChooser fc = new JFileChooser();
                fc.setDialogTitle("Save " + APP_NAME + " " + p.label().toLowerCase() + " report as PDF");
                fc.setSelectedFile(new File("Flood_Victim_Rescue_and_Relief_Network_" + p.label() + "_Report_"
                        + LocalDate.now() + (sys.isDemo() ? "_DEMO" : "") + ".pdf"));
                fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PDF document (*.pdf)", "pdf"));
                if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
                    return;
                File f = fc.getSelectedFile();
                if (!f.getName().toLowerCase().endsWith(".pdf"))
                    f = new File(f.getParentFile(), f.getName() + ".pdf");
                if (f.exists() && JOptionPane.showConfirmDialog(this, f.getName() + " already exists. Replace it?",
                        "Confirm", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
                    return;
                try {
                    sys.savePdf(f, p);
                    say(p.label() + " PDF saved: " + f.getName(), GREEN);
                    reportOut.setForeground(TEXT);
                    reportOut.setText(sys.buildReport(p));
                    reportOut.setCaretPosition(0);
                } catch (Exception ex) {
                    say("Could not save PDF: " + ex.getMessage(), RED);
                    return;
                }
                try {
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
                        Desktop.getDesktop().open(f);
                } catch (Exception ignored) {
                }
            });
            Card c = new Card(new BorderLayout(0, 14));
            JPanel bar = new JPanel(new BorderLayout());
            bar.setOpaque(false);
            bar.add(formRow(label("Report period"), periodBox), BorderLayout.WEST);
            bar.add(toolbar(save, gen, pdf), BorderLayout.EAST);
            c.add(bar, BorderLayout.NORTH);
            c.add(scroll(reportOut), BorderLayout.CENTER);
            return wrap(c);
        }

        static Color NAVY_BTN() {
            return new Color(0x1E4466);
        }

        // ================= dialogs =================
        private void addAreaDialog() {
            String[] labels = { "Area name", "Population", "Affected people", "Severity (1-10)", "Vulnerable people",
                    "Food required", "Food available", "Water required", "Water available", "Medicine required",
                    "Medicine available" };
            Input[] f = new Input[labels.length];
            JPanel form = new JPanel(new GridLayout(0, 4, 12, 10));
            form.setBackground(CARD);
            form.setBorder(new EmptyBorder(8, 6, 4, 6));
            for (int i = 0; i < labels.length; i++) {
                f[i] = new Input(10, "");
                form.add(label(labels[i]));
                form.add(f[i]);
            }
            Combo<String> skill = new Combo<>(new String[] { "MEDICAL", "RESCUE", "LOGISTICS", "COOKING" });
            form.add(label("Needed skill"));
            form.add(skill);
            if (JOptionPane.showConfirmDialog(this, form, "Add affected area", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
                return;
            try {
                String name = f[0].getText().trim();
                if (name.isEmpty() || sys.findArea(name) != null) {
                    say("Area name is empty or already exists", RED);
                    return;
                }
                int[] n = new int[labels.length];
                for (int i = 1; i < labels.length; i++)
                    n[i] = Integer.parseInt(f[i].getText().trim());
                sys.addArea(new Area(name, n[1], n[2], Math.max(1, Math.min(10, n[3])), n[4], n[5], n[6], n[7], n[8],
                        n[9], n[10], (String) skill.getSelectedItem()));
                autoConnect(name);
                refreshAll();
                say("Area added. Roads to nearby places are found automatically", GREEN);
            } catch (NumberFormatException ex) {
                say("All fields except the name must be whole numbers", RED);
            }
        }

        // ================= data refresh =================
        private void refreshAll() {
            String selName = null;
            int sr = areaTable.getSelectedRow();
            if (sr >= 0 && sr < areaTable.getRowCount())
                selName = (String) areaModel.getValueAt(areaTable.convertRowIndexToModel(sr), 1);

            ArrayList<Area> ranked = sys.ranked();
            areaModel.setRowCount(0);
            resultModel.setRowCount(0);
            int rank = 1, affected = 0;
            for (Area a : ranked) {
                affected += a.getAffected();
                areaModel.addRow(new Object[] { rank++, a.getName(), a.getAffected(), a.getSeverity(), a.rainText(),
                        a.riverText(),
                        a.getPriority(), level(a.getPriority()), a.getAssignedVolunteer() });
            }
            if (selName != null)
                selectAreaRow(selName);
            areaDetail.repaint();

            AllocResult lr = sys.getLast();
            if (lr != null)
                for (int i = 0; i < lr.areas.size(); i++)
                    resultModel.addRow(new Object[] { lr.areas.get(i), lr.prio.get(i), lr.cell(0, i), lr.cell(1, i),
                            lr.cell(2, i) });
            allocSummary.setData(lr);

            Object sel = benArea.getSelectedItem();
            benArea.removeAllItems();
            for (Area a : ranked)
                benArea.addItem(a.getName());
            if (sel != null)
                benArea.setSelectedItem(sel);

            benModel.setRowCount(0);
            for (Beneficiary b : sys.getBeneficiaries())
                benModel.addRow(new Object[] { b.getName(), b.getLocation(), b.getFamilyMembers(),
                        b.hasPassword() ? "Created" : "Not created", b,
                        b.hasReceivedRelief() ? "Received" : "Pending" });
            volModel.setRowCount(0);
            int free = 0;
            for (Volunteer v : sys.getVolunteers()) {
                if (v.isAvailable())
                    free++;
                volModel.addRow(new Object[] { v.getName(), v.getLocation(), v.getSkill(),
                        v.isAvailable() ? "Available" : "To " + v.getAssignedArea(), distText(v), pathText(v) });
            }
            foodF.setText("" + sys.getStock(ResourceType.FOOD));
            waterF.setText("" + sys.getStock(ResourceType.WATER));
            medF.setText("" + sys.getStock(ResourceType.MEDICINE));
            kAreas.setText("" + ranked.size());
            kAffected.setText(compact(affected));
            kTop.setText(ranked.isEmpty() ? "-" : ranked.get(0).getName());
            kVol.setText("" + free);
            kPkg.setText("" + sys.getPackageCount());
            chart.setData(ranked);
            donut.setData(ranked);
            int[] stock = new int[3], need = new int[3];
            for (ResourceType t : ResourceType.values()) {
                stock[t.ordinal()] = sys.getStock(t);
                for (Area a : ranked)
                    need[t.ordinal()] += a.need(t);
            }
            coverage.setData(stock, need);
            if (routeMap != null)
                routeMap.refresh(); // keeps the Bangladesh route map in sync with the assignments
        }

        /**
         * Automatic mode: stock, allocation and volunteers are recomputed from the
         * latest readings.
         */
        private void autoRun() {
            if (!sys.isAuto())
                return;
            capture(() -> sys.autoPlan());
            StringBuilder sb = new StringBuilder();
            for (String l : sys.getAutoLog())
                sb.append(l).append("\n\n");
            routes.setForeground(TEXT);
            routes.setText(sb.length() == 0 ? "No volunteer could be assigned automatically." : sb.toString());
            routes.setCaretPosition(0);
        }

        private void selectAreaRow(String name) {
            for (int i = 0; i < areaModel.getRowCount(); i++)
                if (name.equals(areaModel.getValueAt(i, 1))) {
                    int v = areaTable.convertRowIndexToView(i);
                    if (v >= 0) {
                        areaTable.setRowSelectionInterval(v, v);
                        areaTable.scrollRectToVisible(areaTable.getCellRect(v, 0, true));
                    }
                    return;
                }
        }

        /**
         * Jump to the Affected Areas page with this area selected and its details open.
         */
        private void openArea(Area a) {
            show(1);
            selectAreaRow(a.getName());
            areaDetail.setArea(a);
        }

        private static void link(JComponent c, Runnable r) {
            c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            c.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    r.run();
                }
            });
        }

        private void setLiveStatus(String text, Color c) {
            for (Chip ch : liveChips) {
                ch.setText(text);
                ch.setColor(c);
            }
        }

        private void syncModeButtons() {
            for (Btn b : refreshBtns)
                b.setGhost(sys.isDemo());
            for (Btn b : demoBtns)
                b.setGhost(!sys.isDemo());
        }

        /**
         * Simulated monsoon flood for presentations. Clearly labelled DEMO so nobody
         * mistakes it for real data.
         */
        private void startDemo() {
            sys.startDemo();
            routes.setForeground(MUTED);
            routes.setText(
                    "Demo scenario loaded.\nPress \"Assign volunteers\" to see the nearest suitable\nvolunteer and the shortest route for every area.");
            autoRun();
            setLiveStatus("DEMO scenario | simulated", PURPLE);
            syncModeButtons();
            refreshAll();
            say("DEMO flood scenario loaded: simulated monsoon flooding, not real data", PURPLE);
        }

        private void leaveDemo() {
            if (sys.isDemo()) {
                sys.endDemo();
                routes.setForeground(MUTED);
                routes.setText(
                        "Press \"Assign volunteers\" to see the nearest suitable\nvolunteer and the shortest route for every area.");
            }
            syncModeButtons();
            refreshLive();
        }

        /**
         * Downloads live rainfall + river data in the background, then updates every
         * area automatically.
         */
        private void refreshLive() {
            if (fetching || sys.isDemo())
                return;
            fetching = true;
            for (Btn b : refreshBtns)
                b.setEnabled(false);
            setLiveStatus("Updating live data...", BLUE);
            new SwingWorker<ArrayList<Reading>, Void>() {
                @Override
                protected ArrayList<Reading> doInBackground() throws Exception {
                    return LiveFeed.fetchAll();
                }

                @Override
                protected void done() {
                    ArrayList<Reading> rs;
                    try {
                        rs = get();
                    } catch (Exception ex) {
                        rs = LiveFeed.fallback();
                    }
                    fetching = false;
                    for (Btn b : refreshBtns)
                        b.setEnabled(true);
                    if (sys.isDemo())
                        return; // the user switched to the demo while we were downloading
                    int ok = 0;
                    for (Reading r : rs)
                        if (r.live)
                            ok++;
                    sys.applyReadings(rs);
                    autoRun();
                    refreshAll();
                    if (ok > 0) {
                        sys.record("Data", "Live data updated for " + ok + " of " + rs.size() + " districts");
                        setLiveStatus(
                                "LIVE data | updated " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")),
                                GREEN);
                        say(ok == rs.size() ? "Live data updated for all " + ok + " districts"
                                : "Live data for " + ok + " of " + rs.size() + " districts (others estimated)", GREEN);
                    } else {
                        setLiveStatus("Offline | sample estimates", ORANGE);
                        say("No internet connection: showing sample estimates", ORANGE);
                    }
                }
            }.execute();
        }

        private void say(String msg, Color c) {
            toast.show(msg, c);
        }

        /** Text for the automatic "Road distance" column of the Volunteers table. */
        private String distText(Volunteer v) {
            if (v.isAvailable())
                return "-";
            double[] a = GeoRoutes.coordCached(v.getLocation()), b = GeoRoutes.coordCached(v.getAssignedArea());
            if (a == null || b == null)
                return "locating...";
            if (GeoRoutes.air(a, b) < 0.5)
                return "0 km (same place)";
            GeoRoutes.Route r = GeoRoutes.cached(a, b);
            if (r == null) {
                if (System.currentTimeMillis() - GeoRoutes.lastFail < 120000)
                    return String.format(Locale.ROOT, "~%.0f km (estimate)", GeoRoutes.estimate(a, b).km);
                return "calculating...";
            }
            return String.format(Locale.ROOT, "%.0f km", r.km);
        }

        /**
         * The named network path for the same volunteer assignment shown on the route
         * map.
         */
        private String pathText(Volunteer v) {
            if (v.isAvailable())
                return "-";
            Graph map = sys.getMap();
            int from = map.idOf(v.getLocation()), to = map.idOf(v.getAssignedArea());
            if (from < 0 || to < 0)
                return v.getLocation() + " -> " + v.getAssignedArea();
            Graph.Result result = map.dijkstra(from);
            if (Double.isInfinite(result.dist[to]))
                return "No connected road path";
            return map.path(result, to);
        }

        /**
         * A new base / area is connected to its 3 nearest known places automatically,
         * using the real road distance
         * (OSRM road data) in the background. Nothing has to be typed by hand.
         */
        private void autoConnect(String place) {
            if (place == null || place.isBlank() || sys.getMap().hasEdges(place))
                return;
            new SwingWorker<ArrayList<Object[]>, Void>() {
                @Override
                protected ArrayList<Object[]> doInBackground() {
                    ArrayList<Object[]> edges = new ArrayList<>();
                    double[] c = GeoRoutes.locate(place);
                    if (c == null)
                        return edges;
                    ArrayList<Object[]> cand = new ArrayList<>(); // {name, coord, air distance}
                    for (Place p : LiveFeed.PLACES)
                        cand.add(new Object[] { p.name, new double[] { p.lat, p.lon } });
                    for (Object[] h : LiveFeed.HUBS)
                        cand.add(new Object[] { h[0], new double[] { (Double) h[1], (Double) h[2] } });
                    cand.removeIf(o -> ((String) o[0]).equalsIgnoreCase(place.trim()));
                    cand.sort(Comparator.comparingDouble(o -> GeoRoutes.air(c, (double[]) o[1])));
                    for (int i = 0; i < Math.min(3, cand.size()); i++) {
                        GeoRoutes.Route r = GeoRoutes.fetch(c, (double[]) cand.get(i)[1]);
                        edges.add(new Object[] { cand.get(i)[0], Math.max(1, Math.round(r.km)) });
                    }
                    return edges;
                }

                @Override
                protected void done() {
                    try {
                        ArrayList<Object[]> edges = get();
                        for (Object[] e : edges)
                            sys.addRoad(place, (String) e[0], ((Number) e[1]).doubleValue());
                        if (edges.isEmpty())
                            say("Could not find \"" + place + "\" on the map. Check the spelling", ORANGE);
                        else {
                            autoRun();
                            refreshAll();
                            say(place + " connected to " + edges.size() + " nearby places (real road distance)", GREEN);
                        }
                    } catch (Exception ex) {
                        say("Could not connect " + place + " automatically", ORANGE);
                    }
                }
            }.execute();
        }

        /**
         * Adds a road between two typed places with the real road distance found
         * automatically.
         */
        private void autoRoad(String a, String b) {
            say("Finding the road distance " + a + " to " + b + " ...", BLUE);
            new SwingWorker<Double, Void>() {
                @Override
                protected Double doInBackground() {
                    double[] pa = GeoRoutes.locate(a), pb = GeoRoutes.locate(b);
                    return pa == null || pb == null ? null : Double.valueOf(Math.round(GeoRoutes.fetch(pa, pb).km));
                }

                @Override
                protected void done() {
                    try {
                        Double km = get();
                        if (km == null) {
                            say("Could not find one of the places. Check the spelling", RED);
                            return;
                        }
                        sys.addRoad(a, b, Math.max(1, km));
                        say(a + " to " + b + ": " + String.format(Locale.ROOT, "%.0f km", km)
                                + " (added to the road map)",
                                GREEN);
                    } catch (Exception ex) {
                        say("Could not calculate the distance", RED);
                    }
                }
            }.execute();
        }

        private String capture(Runnable r) {
            PrintStream old = System.out;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8)) {
                System.setOut(ps);
                r.run();
            } finally {
                System.setOut(old);
            }
            return bos.toString(StandardCharsets.UTF_8);
        }

        // ================= navigation =================
        private JPanel sidebar() {
            JPanel p = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setPaint(new GradientPaint(0, 0, SIDE_TOP, 0, getHeight(), SIDE_BOT));
                    g2.fillRect(0, 0, getWidth(), getHeight());
                    orb(g2, 30 + 24 * Math.sin(wavePhase * 0.3), 30 + 16 * Math.cos(wavePhase * 0.25), 220,
                            new Color(0x19D3C5), 46);
                    orb(g2, getWidth(), getHeight() * (0.55 + 0.05 * Math.sin(wavePhase * 0.2)), 240,
                            new Color(0x7C5CBF), 46);
                    waves(g2, 0, getWidth(), getHeight(), getHeight() - 100, wavePhase,
                            new Color[] { new Color(25, 211, 197, 38), new Color(79, 140, 255, 44),
                                    new Color(176, 124, 255, 52) },
                            1.0);
                    g2.setColor(new Color(255, 255, 255, 18));
                    g2.fillRect(getWidth() - 1, 0, 1, getHeight());
                    g2.dispose();
                }
            };
            p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
            p.setPreferredSize(new Dimension(236, 0));
            p.setBorder(new EmptyBorder(18, 16, 14, 16));
            Logo logo = new Logo();
            logo.setAlignmentX(0);
            p.add(logo);
            p.add(Box.createVerticalStrut(18));
            JLabel menu = new JLabel("MENU");
            menu.setFont(new Font(FONT, Font.BOLD, 11));
            menu.setForeground(new Color(0x6F8AA3));
            menu.setBorder(new EmptyBorder(0, 14, 8, 0));
            menu.setAlignmentX(0);
            p.add(menu);
            String[] names = { "Dashboard", "Affected Areas", "Resources", "Beneficiaries", "Volunteers", "Route Map",
                    "Reports" };
            int[] icons = { 0, 1, 2, 3, 4, 1, 5 };
            for (int i = 0; i < names.length; i++) {
                NavButton b = new NavButton(names[i], icons[i], NAV_COLORS[i]);
                final int idx = i;
                b.addActionListener(e -> show(idx));
                b.setAlignmentX(0);
                navButtons.add(b);
                p.add(b);
                p.add(Box.createVerticalStrut(2));
            }
            p.add(Box.createVerticalGlue());
            JLabel who = new JLabel("Signed in as Administrator");
            who.setFont(SMALL_BOLD);
            who.setForeground(new Color(0x6FE3A8));
            who.setBorder(new EmptyBorder(0, 14, 8, 0));
            who.setAlignmentX(0);
            p.add(who);
            Btn out = new Btn("Log out", new Color(0xFF8A80), true);
            out.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            out.setAlignmentX(0);
            out.addActionListener(e -> {
                dispose();
                onLogout.run();
            });
            p.add(out);
            p.add(Box.createVerticalStrut(14));
            JLabel foot = new JLabel("<html>" + LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))
                    + "<br><span style='color:#6F8AA3'>Data: Open-Meteo + GloFAS</span></html>");
            foot.setFont(SMALL);
            foot.setForeground(new Color(0x8FB3C7));
            foot.setBorder(new EmptyBorder(0, 14, 0, 0));
            foot.setAlignmentX(0);
            p.add(foot);
            return p;
        }

        private void addPage(String title, String subtitle, JPanel body) {
            JPanel page = new JPanel(new BorderLayout(0, 18));
            page.setOpaque(false);
            page.setBorder(new EmptyBorder(24, 28, 22, 28));
            JPanel left = new JPanel();
            left.setOpaque(false);
            left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
            JLabel t = new GradLabel(title);
            t.setFont(new Font(FONT, Font.BOLD, 26));
            t.setForeground(TEXT);
            t.setAlignmentX(0);
            JLabel s = new JLabel(subtitle);
            s.setFont(BASE);
            s.setForeground(MUTED);
            s.setAlignmentX(0);
            left.add(t);
            left.add(Box.createVerticalStrut(3));
            left.add(s);
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
            right.setOpaque(false);
            Btn lb = new Btn("Live data", ACCENT), db = new Btn("Demo scenario", PURPLE);
            lb.setBorder(new EmptyBorder(8, 16, 8, 16));
            db.setBorder(new EmptyBorder(8, 16, 8, 16));
            lb.setToolTipText("Switch to real rainfall and river data (refreshes now)");
            db.setToolTipText("Load a simulated monsoon flood for presentations");
            lb.addActionListener(e -> leaveDemo());
            db.addActionListener(e -> startDemo());
            refreshBtns.add(lb);
            demoBtns.add(db);
            Chip lc = new Chip("Connecting...", BLUE, true);
            liveChips.add(lc);
            right.add(db);
            right.add(lb);
            right.add(lc);
            JPanel head = new JPanel(new BorderLayout());
            head.setOpaque(false);
            head.add(left, BorderLayout.WEST);
            head.add(right, BorderLayout.EAST);
            page.add(head, BorderLayout.NORTH);
            page.add(body, BorderLayout.CENTER);
            pageHost.add(page, title);
            pageNames.add(title);
        }

        private void show(int i) {
            currentPage = i;
            pages.show(pageHost, pageNames.get(i));
            for (int k = 0; k < navButtons.size(); k++)
                navButtons.get(k).setActive(k == i);
            if (i == 0)
                chart.replay(); // bars grow in every time the dashboard opens
            if (i == 5)
                routeMap.refresh(); // the map page only needs its own data (faster to open)
            else
                refreshAll();
        }

        // ================= factories =================
        private static DefaultTableModel model(String... cols) {
            return new DefaultTableModel(cols, 0) {
                @Override
                public boolean isCellEditable(int r, int c) {
                    return false;
                }
            };
        }

        private static void widths(JTable t, int... w) {
            for (int i = 0; i < w.length; i++)
                t.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        }

        private static JScrollPane scroll(Component c) {
            JScrollPane sp = new JScrollPane(c);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setViewportBorder(BorderFactory.createEmptyBorder());
            sp.getViewport().setBackground(CARD);
            sp.getVerticalScrollBar().setUI(new ThinScrollBarUI());
            sp.getHorizontalScrollBar().setUI(new ThinScrollBarUI());
            sp.getVerticalScrollBar().setPreferredSize(new Dimension(10, 0));
            sp.getHorizontalScrollBar().setPreferredSize(new Dimension(0, 10));
            sp.getVerticalScrollBar().setUnitIncrement(16);
            return sp;
        }

        private static JPanel wrap(JComponent c) {
            JPanel p = new JPanel(new BorderLayout());
            p.setOpaque(false);
            p.add(c);
            return p;
        }

        static JPanel toolbar(Component... cs) {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            p.setOpaque(false);
            for (Component c : cs)
                p.add(c);
            return p;
        }

        private static JPanel formRow(Component... cs) {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
            p.setOpaque(false);
            for (Component c : cs)
                p.add(c);
            return p;
        }

        static JLabel label(String s) {
            JLabel l = new JLabel(s);
            l.setFont(SMALL_BOLD);
            l.setForeground(MUTED);
            return l;
        }

        private static JLabel muted(String s) {
            JLabel l = new JLabel(s);
            l.setFont(BASE);
            l.setForeground(MUTED);
            return l;
        }

        private static JLabel big() {
            JLabel l = new JLabel("-");
            l.setFont(new Font(FONT, Font.BOLD, 24));
            l.setForeground(TEXT);
            return l;
        }

        static JPanel heading(String title, String sub) {
            JPanel p = new JPanel();
            p.setOpaque(false);
            p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
            JLabel t = new JLabel(title);
            t.setFont(new Font(FONT, Font.BOLD, 16));
            t.setForeground(TEXT);
            t.setAlignmentX(0);
            JLabel s = new JLabel(sub);
            s.setFont(SMALL);
            s.setForeground(MUTED);
            s.setAlignmentX(0);
            p.add(t);
            p.add(Box.createVerticalStrut(2));
            p.add(s);
            return p;
        }

        private static JTextArea mono() {
            JTextArea t = new JTextArea();
            t.setEditable(false);
            t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            t.setForeground(TEXT);
            t.setBorder(new EmptyBorder(10, 12, 10, 12));
            t.setLineWrap(true);
            t.setWrapStyleWord(true);
            return t;
        }

        // ================= icons =================
        static void icon(Graphics2D g, int type, double cx, double cy, double s, Color c) {
            double u = s / 10, x = cx - s / 2, y = cy - s / 2;
            g.setColor(c);
            g.setStroke(new BasicStroke((float) Math.max(1.4, u * 0.9), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (type) {
                case 0:
                    for (int i = 0; i < 2; i++)
                        for (int j = 0; j < 2; j++)
                            g.draw(new RoundRectangle2D.Double(x + u * (1 + i * 4.4), y + u * (1 + j * 4.4), u * 3.6,
                                    u * 3.6, u, u));
                    break;
                case 1: {
                    Path2D p = new Path2D.Double();
                    p.moveTo(cx, y + 9.3 * u);
                    p.curveTo(x + 0.6 * u, y + 5.8 * u, x + 1.2 * u, y + 0.8 * u, cx, y + 0.8 * u);
                    p.curveTo(x + 8.8 * u, y + 0.8 * u, x + 9.4 * u, y + 5.8 * u, cx, y + 9.3 * u);
                    p.closePath();
                    g.draw(p);
                    g.draw(new Ellipse2D.Double(cx - 1.4 * u, y + 2.8 * u, 2.8 * u, 2.8 * u));
                    break;
                }
                case 2:
                    g.draw(new RoundRectangle2D.Double(x + 1 * u, y + 2.5 * u, 8 * u, 6.5 * u, u, u));
                    g.draw(new Line2D.Double(x + 1 * u, y + 5.3 * u, x + 9 * u, y + 5.3 * u));
                    g.draw(new Line2D.Double(cx, y + 5.3 * u, cx, y + 7.2 * u));
                    break;
                case 3:
                    g.draw(new Ellipse2D.Double(x + 1.8 * u, y + 1.6 * u, 3.4 * u, 3.4 * u));
                    g.draw(new Arc2D.Double(x + 0.6 * u, y + 6 * u, 5.8 * u, 5 * u, 0, 180, Arc2D.OPEN));
                    g.draw(new Ellipse2D.Double(x + 5.8 * u, y + 2.2 * u, 2.8 * u, 2.8 * u));
                    g.draw(new Arc2D.Double(x + 5.4 * u, y + 6.2 * u, 4.2 * u, 4 * u, 0, 180, Arc2D.OPEN));
                    break;
                case 4:
                    g.draw(new Ellipse2D.Double(cx - 1.9 * u, y + 0.9 * u, 3.8 * u, 3.8 * u));
                    g.draw(new Arc2D.Double(x + 1.2 * u, y + 6 * u, 7.6 * u, 6 * u, 0, 180, Arc2D.OPEN));
                    break;
                case 5:
                    g.draw(new RoundRectangle2D.Double(x + 2 * u, y + 0.8 * u, 6 * u, 8.4 * u, u, u));
                    g.draw(new Line2D.Double(x + 3.7 * u, y + 4 * u, x + 6.3 * u, y + 4 * u));
                    g.draw(new Line2D.Double(x + 3.7 * u, y + 6.2 * u, x + 6.3 * u, y + 6.2 * u));
                    break;
                case 6: {
                    Path2D p = new Path2D.Double();
                    p.moveTo(cx, y + 1 * u);
                    p.lineTo(x + 9.4 * u, y + 9 * u);
                    p.lineTo(x + 0.6 * u, y + 9 * u);
                    p.closePath();
                    g.draw(p);
                    g.draw(new Line2D.Double(cx, y + 4 * u, cx, y + 6.2 * u));
                    g.fill(new Ellipse2D.Double(cx - 0.45 * u, y + 7.2 * u, 0.9 * u, 0.9 * u));
                    break;
                }
                default:
                    for (int k = 0; k < 3; k++) {
                        double yy = y + (3 + k * 2.6) * u;
                        Path2D p = new Path2D.Double();
                        p.moveTo(x + 0.5 * u, yy);
                        p.curveTo(x + 2.5 * u, yy - 2 * u, x + 3.5 * u, yy - 2 * u, cx, yy);
                        p.curveTo(x + 6.5 * u, yy + 2 * u, x + 7.5 * u, yy + 2 * u, x + 9.5 * u, yy);
                        g.draw(p);
                    }
            }
        }

        // ================= custom components =================
        static class Card extends JPanel {
            Card(LayoutManager lm) {
                super(lm);
                setOpaque(false);
                setBorder(new EmptyBorder(20, 22, 22, 22));
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                for (int i = 5; i >= 1; i--) {
                    g2.setColor(new Color(15, 35, 70, 7));
                    g2.fillRoundRect(4 - i, 2 - i + 4, w - 8 + 2 * i, h - 8 + 2 * i, 20 + i * 2, 20 + i * 2);
                }
                RoundRectangle2D cr = new RoundRectangle2D.Double(4, 2, w - 8, h - 8, 20, 20);
                g2.setPaint(new GradientPaint(0, 0, Color.WHITE, 0, h, new Color(0xF8FAFD)));
                g2.fill(cr);
                Shape oldClip = g2.getClip();
                g2.setClip(cr);
                g2.setPaint(new GradientPaint(4, 0, ACCENT, w - 4, 0, PURPLE));
                g2.fillRect(4, 2, w - 8, 3);
                g2.setClip(oldClip);
                g2.setPaint(null);
                g2.setColor(LINE);
                g2.drawRoundRect(4, 2, w - 9, h - 9, 20, 20);
                g2.dispose();
            }
        }

        static class IconBadge extends JComponent {
            private final int icon;

            IconBadge(int icon, Color color) {
                this.icon = icon;
                setPreferredSize(new Dimension(46, 46));
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(new Color(255, 255, 255, 48));
                g2.fillOval(0, 0, 44, 44);
                g2.setColor(new Color(255, 255, 255, 70));
                g2.setStroke(new BasicStroke(1.2f));
                g2.drawOval(0, 0, 43, 43);
                icon(g2, icon, 22, 22, 21, Color.WHITE);
                g2.dispose();
            }
        }

        /**
         * Colourful gradient KPI tile (white text on the accent colour) with a slowly
         * moving shine.
         */
        static class KpiCard extends Card {
            private final Color accent;

            KpiCard(String title, JLabel value, int icon, Color color) {
                super(new BorderLayout(12, 0));
                this.accent = color;
                setBorder(new EmptyBorder(16, 18, 18, 10));
                JPanel text = new JPanel();
                text.setOpaque(false);
                text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
                JLabel t = new JLabel(title.toUpperCase());
                t.setFont(new Font(FONT, Font.BOLD, 10));
                t.setForeground(new Color(255, 255, 255, 215));
                t.setAlignmentX(0);
                value.setForeground(Color.WHITE);
                value.setAlignmentX(0);
                text.add(Box.createVerticalGlue());
                text.add(t);
                text.add(Box.createVerticalStrut(2));
                text.add(value);
                text.add(Box.createVerticalGlue());
                add(new IconBadge(icon, color), BorderLayout.WEST);
                add(text, BorderLayout.CENTER);
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                for (int i = 4; i >= 1; i--) {
                    g2.setColor(alpha(accent, 16));
                    g2.fillRoundRect(4 - i, 2 - i + 5, w - 8 + 2 * i, h - 8 + 2 * i, 20 + i * 2, 20 + i * 2);
                }
                RoundRectangle2D card = new RoundRectangle2D.Double(4, 2, w - 8, h - 8, 20, 20);
                g2.setPaint(new GradientPaint(4, 2, mixC(accent, Color.WHITE, 0.14), w, h,
                        mixC(accent, new Color(0x1B1F4B), 0.38)));
                g2.fill(card);
                g2.setClip(card);
                g2.setColor(new Color(255, 255, 255, 30));
                g2.fillOval((int) (w - 70 + 8 * Math.sin(wavePhase * 0.5)), -34, 120, 120);
                g2.setColor(new Color(255, 255, 255, 20));
                g2.fillOval((int) (w - 120 + 10 * Math.cos(wavePhase * 0.4)), h - 48, 110, 110);
                // moving shine band
                double sx = (((wavePhase * 0.10) % 2.2) - 0.5) * w;
                g2.setPaint(new GradientPaint((float) (sx - 46), 0, new Color(255, 255, 255, 0), (float) sx, 0,
                        new Color(255, 255, 255, 44)));
                g2.fill(new java.awt.geom.Rectangle2D.Double(sx - 46, 0, 46, h));
                g2.setPaint(new GradientPaint((float) sx, 0, new Color(255, 255, 255, 44), (float) (sx + 46), 0,
                        new Color(255, 255, 255, 0)));
                g2.fill(new java.awt.geom.Rectangle2D.Double(sx, 0, 46, h));
                g2.setPaint(null);
                g2.dispose();
            }
        }

        /** Page title painted with a teal-to-purple gradient. */
        static class GradLabel extends JLabel {
            GradLabel(String s) {
                super(s);
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                int w = Math.max(1, fm.stringWidth(getText()));
                g2.setPaint(new GradientPaint(0, 0, new Color(0x0B7A8E), w, 0, new Color(0x7C5CBF)));
                g2.drawString(getText(), 0, fm.getAscent() + (getHeight() - fm.getHeight()) / 2);
                g2.dispose();
            }
        }

        /** Soft pastel background with colour glows behind every page. */
        static class BgPanel extends JPanel {
            BgPanel() {
                super(new BorderLayout());
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                g2.setPaint(new GradientPaint(0, 0, new Color(0xE6F3F6), w, h, new Color(0xF1ECFA)));
                g2.fillRect(0, 0, w, h);
                orb(g2, w * 0.88, h * 0.08, 380, new Color(0x19D3C5), 40);
                orb(g2, w * 0.38, h * 1.02, 430, new Color(0xFF8FC7), 32);
                orb(g2, w * 0.62, h * 0.55, 320, new Color(0xFFC857), 22);
                g2.dispose();
            }
        }

        /** Animated welcome banner shown at the top of the dashboard. */
        static class WelcomeBanner extends JComponent {
            WelcomeBanner() {
                setPreferredSize(new Dimension(300, 96));
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                for (int i = 4; i >= 1; i--) {
                    g2.setColor(new Color(60, 40, 140, 14));
                    g2.fillRoundRect(4 - i, 2 - i + 5, w - 8 + 2 * i, h - 8 + 2 * i, 24 + i * 2, 24 + i * 2);
                }
                RoundRectangle2D rr = new RoundRectangle2D.Double(4, 2, w - 8, h - 8, 24, 24);
                g2.setPaint(new GradientPaint(0, 0, new Color(0x0E8E94), w, h, new Color(0x6A4FC0)));
                g2.fill(rr);
                g2.setClip(rr);
                g2.setPaint(new GradientPaint(w * 0.55f, 0, alpha(new Color(0xFF6B9D), 0), w, 0,
                        alpha(new Color(0xFF6B9D), 130)));
                g2.fillRect(0, 0, w, h);
                orb(g2, w * 0.18 + 40 * Math.sin(wavePhase * 0.25), 10, 150, Color.WHITE, 40);
                waves(g2, 0, w, h, h - 36, wavePhase, new Color[] { new Color(255, 255, 255, 26),
                        new Color(255, 255, 255, 34), new Color(255, 255, 255, 44) }, 0.9);
                int hr = LocalTime.now().getHour();
                String greet = hr < 12 ? "Good morning" : hr < 17 ? "Good afternoon" : "Good evening";
                g2.setColor(Color.WHITE);
                g2.setFont(new Font(FONT, Font.BOLD, 19));
                g2.drawString("Welcome to " + APP_NAME, 30, 40);
                g2.setColor(new Color(255, 255, 255, 225));
                g2.setFont(new Font(FONT, Font.PLAIN, 13));
                g2.drawString(greet + "! The most urgent areas get relief, volunteers and supplies first.", 30, 66);
                String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH));
                g2.setFont(new Font(FONT, Font.BOLD, 12));
                int dw = g2.getFontMetrics().stringWidth(date) + 28, dx = w - 150 - dw;
                g2.setColor(new Color(255, 255, 255, 46));
                g2.fillRoundRect(dx, h / 2 - 17, dw, 28, 28, 28);
                g2.setColor(Color.WHITE);
                g2.drawString(date, dx + 14, h / 2 + 2);
                icon(g2, 7, w - 78, h / 2.0 - 4 + 2 * Math.sin(wavePhase * 0.8), 54, new Color(255, 255, 255, 190));
                g2.dispose();
            }
        }

        static class Chip extends JLabel {
            private Color c;
            private final boolean dot;

            void setColor(Color col) {
                c = col;
                setForeground(col);
                repaint();
            }

            Chip(String t, Color c, boolean dot) {
                super(t);
                this.c = c;
                this.dot = dot;
                setFont(SMALL_BOLD);
                setForeground(c);
                setOpaque(false);
                setBorder(new EmptyBorder(6, dot ? 26 : 14, 6, 14));
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(alpha(c, 26));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                if (dot) {
                    double pu = 0.5 + 0.5 * Math.sin(wavePhase * 2.2), rr = 4 + 6 * pu;
                    g2.setColor(alpha(c, (int) (80 * (1 - pu))));
                    g2.fill(new Ellipse2D.Double(16 - rr, getHeight() / 2.0 - rr, 2 * rr, 2 * rr));
                    g2.setColor(c);
                    g2.fillOval(12, getHeight() / 2 - 4, 8, 8);
                }
                g2.dispose();
                super.paintComponent(g);
            }
        }

        static class Logo extends JComponent {
            Logo() {
                setPreferredSize(new Dimension(204, 50));
                setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setPaint(new GradientPaint(0, 0, new Color(0x19B5B7), 44, 44, new Color(0x0B6E80)));
                g2.fillRoundRect(0, 3, 44, 44, 14, 14);
                icon(g2, 7, 22, 25, 26, Color.WHITE);
                g2.setColor(Color.WHITE);
                g2.setFont(new Font(FONT, Font.BOLD, 13));
                g2.drawString("Flood Victim Rescue", 54, 22);
                g2.drawString("and Relief Network", 54, 39);
                g2.dispose();
            }
        }

        static class Btn extends JButton {
            private final Color base;
            private boolean ghost;
            private boolean over, down;

            Btn(String text, Color base) {
                this(text, base, false);
            }

            Btn(String text, Color base, boolean ghost) {
                super(text);
                this.base = base;
                this.ghost = ghost;
                setContentAreaFilled(false);
                setBorderPainted(false);
                setFocusPainted(false);
                setOpaque(false);
                setForeground(ghost ? base : Color.WHITE);
                setFont(BOLD);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setBorder(new EmptyBorder(10, 20, 10, 20));
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseEntered(MouseEvent e) {
                        over = true;
                        repaint();
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        over = false;
                        down = false;
                        repaint();
                    }

                    @Override
                    public void mousePressed(MouseEvent e) {
                        down = true;
                        repaint();
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        down = false;
                        repaint();
                    }
                });
            }

            void setGhost(boolean g) {
                ghost = g;
                setForeground(g ? base : Color.WHITE);
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                if (ghost) {
                    if (over) {
                        g2.setColor(alpha(base, 24));
                        g2.fillRoundRect(0, 0, w, h, 12, 12);
                    }
                    g2.setColor(alpha(base, 160));
                    g2.setStroke(new BasicStroke(1.2f));
                    g2.drawRoundRect(0, 0, w - 1, h - 1, 12, 12);
                } else {
                    if (over && !down) {
                        g2.setColor(alpha(base, 40));
                        g2.fillRoundRect(-2, 0, w + 4, h + 3, 16, 16);
                    }
                    Color top = down ? base.darker() : mixC(base, Color.WHITE, over ? 0.30 : 0.16);
                    Color bot = down ? base.darker().darker() : mixC(base, Color.BLACK, over ? 0.18 : 0.10);
                    g2.setPaint(new GradientPaint(0, 0, top, 0, h, bot));
                    g2.fillRoundRect(0, 0, w, h, 12, 12);
                    g2.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 60), 0, h / 2f,
                            new Color(255, 255, 255, 0)));
                    g2.fillRoundRect(1, 1, w - 2, h / 2, 12, 12);
                }
                g2.dispose();
                super.paintComponent(g);
            }
        }

        static class NavButton extends JButton {
            private boolean active, over;
            private final int icon;
            private final Color accent;

            NavButton(String text, int icon, Color accent) {
                super(text);
                this.icon = icon;
                this.accent = accent;
                setContentAreaFilled(false);
                setBorderPainted(false);
                setFocusPainted(false);
                setOpaque(false);
                setForeground(new Color(0xB5C7D8));
                setFont(new Font(FONT, Font.PLAIN, 14));
                setHorizontalAlignment(SwingConstants.LEFT);
                setBorder(new EmptyBorder(9, 48, 9, 12));
                setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseEntered(MouseEvent e) {
                        over = true;
                        repaint();
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        over = false;
                        repaint();
                    }
                });
            }

            void setActive(boolean a) {
                active = a;
                setForeground(a ? Color.WHITE : new Color(0xB5C7D8));
                setFont(new Font(FONT, a ? Font.BOLD : Font.PLAIN, 14));
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                if (active) {
                    g2.setPaint(new GradientPaint(0, 0, alpha(accent, 78), getWidth(), 0, alpha(accent, 8)));
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                    g2.setPaint(null);
                } else if (over) {
                    g2.setColor(new Color(255, 255, 255, 14));
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                }
                if (active) {
                    g2.setColor(accent);
                    g2.fillRoundRect(0, 10, 4, getHeight() - 20, 4, 4);
                }
                icon(g2, icon, 26, getHeight() / 2.0, 18, active || over ? accent : new Color(0x8FA9BF));
                g2.dispose();
                super.paintComponent(g);
            }
        }

        static class Input extends JTextField {
            private final String hint;
            private boolean focused;

            Input(int cols, String hint) {
                super(cols);
                this.hint = hint;
                setFont(BASE);
                setForeground(TEXT);
                setCaretColor(ACCENT);
                setOpaque(false);
                setBorder(new EmptyBorder(9, 13, 9, 13));
                addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent e) {
                        focused = true;
                        repaint();
                    }

                    @Override
                    public void focusLost(FocusEvent e) {
                        focused = false;
                        repaint();
                    }
                });
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                if (focused) {
                    g2.setColor(alpha(ACCENT, 50));
                    g2.setStroke(new BasicStroke(3f));
                    g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 12, 12);
                }
                g2.setColor(focused ? ACCENT : new Color(0xCFD7E1));
                g2.setStroke(new BasicStroke(1.2f));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.dispose();
                super.paintComponent(g);
                if (getText().isEmpty() && !hint.isEmpty()) {
                    Graphics2D h = aa(g);
                    h.setColor(new Color(0xA3AEBB));
                    h.setFont(BASE);
                    h.drawString(hint, getInsets().left,
                            (getHeight() + h.getFontMetrics().getAscent() - h.getFontMetrics().getDescent()) / 2);
                    h.dispose();
                }
            }
        }

        static class Combo<E> extends JComboBox<E> {
            Combo() {
                super();
                init();
            }

            Combo(E[] items) {
                super(items);
                init();
            }

            private void init() {
                setFont(BASE);
                setOpaque(false);
                setBackground(Color.WHITE);
                setForeground(TEXT);
                setUI(new BasicComboBoxUI() {
                    @Override
                    protected JButton createArrowButton() {
                        JButton b = new JButton() {
                            @Override
                            protected void paintComponent(Graphics g) {
                                Graphics2D g2 = aa(g);
                                g2.setColor(MUTED);
                                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                                int cx = getWidth() / 2, cy = getHeight() / 2;
                                g2.drawLine(cx - 4, cy - 2, cx, cy + 2);
                                g2.drawLine(cx, cy + 2, cx + 4, cy - 2);
                                g2.dispose();
                            }
                        };
                        b.setBorder(null);
                        b.setContentAreaFilled(false);
                        b.setFocusPainted(false);
                        b.setOpaque(false);
                        return b;
                    }

                    @Override
                    public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
                    }
                });
                setBorder(new EmptyBorder(0, 6, 0, 4));
                setRenderer(new DefaultListCellRenderer() {
                    @Override
                    public Component getListCellRendererComponent(JList<?> list, Object v, int i, boolean sel,
                            boolean f) {
                        JLabel l = (JLabel) super.getListCellRendererComponent(list, v, i, sel, false);
                        l.setBorder(new EmptyBorder(7, 10, 7, 10));
                        l.setFont(BASE);
                        l.setOpaque(i >= 0);
                        l.setBackground(sel ? SEL : Color.WHITE);
                        l.setForeground(TEXT);
                        return l;
                    }
                });
            }

            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(Math.max(d.width, 130), 38);
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.setColor(new Color(0xCFD7E1));
                g2.setStroke(new BasicStroke(1.2f));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        }

        static class ThinScrollBarUI extends BasicScrollBarUI {
            @Override
            protected void configureScrollBarColors() {
                thumbColor = new Color(0xC9D2DC);
                trackColor = CARD;
            }

            private JButton zero() {
                JButton b = new JButton();
                Dimension d = new Dimension(0, 0);
                b.setPreferredSize(d);
                b.setMinimumSize(d);
                b.setMaximumSize(d);
                return b;
            }

            @Override
            protected JButton createDecreaseButton(int o) {
                return zero();
            }

            @Override
            protected JButton createIncreaseButton(int o) {
                return zero();
            }

            @Override
            protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            }

            @Override
            protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                if (r.isEmpty() || !scrollbar.isEnabled())
                    return;
                Graphics2D g2 = aa(g);
                g2.setColor(thumbColor);
                g2.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 8, 8);
                g2.dispose();
            }
        }

        /** Floating message that fades out (replaces a status bar). */
        static class Toast extends JComponent {
            private String msg = "";
            private Color color = GREEN;
            private float alpha = 0f;
            private final javax.swing.Timer fade, hold;

            Toast() {
                fade = new javax.swing.Timer(30, e -> {
                    alpha -= 0.08f;
                    if (alpha <= 0f) {
                        alpha = 0f;
                        ((javax.swing.Timer) e.getSource()).stop();
                    }
                    repaint();
                });
                hold = new javax.swing.Timer(3200, e -> {
                    ((javax.swing.Timer) e.getSource()).stop();
                    fade.start();
                });
                setOpaque(false);
            }

            void show(String m, Color c) {
                msg = m;
                color = c;
                alpha = 1f;
                fade.stop();
                hold.restart();
                repaint();
            }

            @Override
            public boolean contains(int x, int y) {
                return false;
            }

            @Override
            protected void paintComponent(Graphics g) {
                if (alpha <= 0f)
                    return;
                Graphics2D g2 = aa(g);
                g2.setComposite(AlphaComposite.SrcOver.derive(Math.min(1f, alpha)));
                g2.setFont(BOLD);
                int tw = g2.getFontMetrics().stringWidth(msg), w = tw + 70, h = 46;
                int x = (getWidth() - w) / 2, y = getHeight() - h - 30;
                for (int i = 3; i >= 1; i--) {
                    g2.setColor(new Color(0, 0, 0, 14));
                    g2.fillRoundRect(x - i, y - i + 4, w + 2 * i, h + 2 * i, 26, 26);
                }
                g2.setColor(new Color(0x16202C));
                g2.fillRoundRect(x, y, w, h, 24, 24);
                g2.setColor(color);
                g2.fillOval(x + 20, y + h / 2 - 5, 10, 10);
                g2.setColor(Color.WHITE);
                g2.drawString(msg, x + 42, y + h / 2 + 5);
                g2.dispose();
            }
        }

        // ================= signature pad =================
        /**
         * A small drawing box where the beneficiary signs with the mouse (or touch
         * screen / pen).
         */
        static class SignaturePad extends JComponent {
            static final int PW = 440, PH = 170;
            private final ArrayList<ArrayList<int[]>> strokes = new ArrayList<>();
            private ArrayList<int[]> cur;

            SignaturePad() {
                Dimension d = new Dimension(PW, PH);
                setPreferredSize(d);
                setMinimumSize(d);
                setMaximumSize(d);
                setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
                MouseAdapter ma = new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        cur = new ArrayList<>();
                        cur.add(new int[] { e.getX(), e.getY() });
                        strokes.add(cur);
                        repaint();
                    }

                    @Override
                    public void mouseDragged(MouseEvent e) {
                        if (cur != null) {
                            cur.add(new int[] { e.getX(), e.getY() });
                            repaint();
                        }
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        cur = null;
                    }
                };
                addMouseListener(ma);
                addMouseMotionListener(ma);
            }

            /**
             * Too little ink (a tiny dot or accidental click) does not count as a
             * signature.
             */
            boolean isEmpty() {
                int n = 0;
                for (ArrayList<int[]> s : strokes)
                    n += s.size();
                return n < 6;
            }

            void clear() {
                strokes.clear();
                cur = null;
                repaint();
            }

            ArrayList<ArrayList<int[]>> copy() {
                ArrayList<ArrayList<int[]>> out = new ArrayList<>();
                for (ArrayList<int[]> s : strokes) {
                    ArrayList<int[]> c = new ArrayList<>();
                    for (int[] p : s)
                        c.add(new int[] { p[0], p[1] });
                    out.add(c);
                }
                return out;
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, w - 1, h - 1, 14, 14);
                g2.setColor(new Color(0xCFD7E1));
                g2.setStroke(new BasicStroke(1.2f));
                g2.drawRoundRect(0, 0, w - 1, h - 1, 14, 14);
                g2.setColor(new Color(0xD9E0E8));
                g2.drawLine(20, h - 38, w - 20, h - 38);
                g2.setColor(MUTED);
                g2.setFont(new Font(FONT, Font.BOLD, 13));
                g2.drawString("x", 20, h - 44);
                if (strokes.isEmpty()) {
                    g2.setColor(new Color(0xA3AEBB));
                    g2.setFont(BASE);
                    String hint = "Sign here with the mouse";
                    g2.drawString(hint, (w - g2.getFontMetrics().stringWidth(hint)) / 2, h / 2 - 8);
                }
                g2.setColor(INK);
                g2.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (ArrayList<int[]> s : strokes) {
                    Path2D path = new Path2D.Double();
                    for (int i = 0; i < s.size(); i++) {
                        if (i == 0)
                            path.moveTo(s.get(i)[0], s.get(i)[1]);
                        else
                            path.lineTo(s.get(i)[0], s.get(i)[1]);
                    }
                    if (s.size() == 1)
                        path.lineTo(s.get(0)[0] + 0.1, s.get(0)[1]);
                    g2.draw(path);
                }
                g2.dispose();
            }
        }

        /**
         * The "Signature" column: an "Awaiting signature" tag for pending families, the
         * drawn signature once signed.
         */
        static class SignatureRenderer extends JPanel implements TableCellRenderer {
            private Beneficiary b;
            private Color bg = CARD;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                b = v instanceof Beneficiary ? (Beneficiary) v : null;
                bg = rowBg(t, s, r);
                return this;
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                g2.setColor(bg);
                g2.fillRect(0, 0, w, h);
                g2.setColor(ROW_LINE);
                g2.drawLine(0, h - 1, w, h - 1);
                if (b != null && b.hasReceivedRelief()) {
                    if (!b.getSignature().isEmpty())
                        drawSig(g2, b.getSignature(), 14, 6, Math.min(w - 28, 130), h - 12, INK, 1.6f);
                    else {
                        g2.setColor(INK);
                        g2.setFont(new Font(Font.SERIF, Font.ITALIC, 17));
                        g2.drawString(fit(b.getTypedSign(), g2, w - 28), 14, h / 2 + 6);
                    }
                } else {
                    int bw = 142, bh = 26, y = (h - bh) / 2;
                    g2.setColor(alpha(ORANGE, 28));
                    g2.fillRoundRect(12, y, bw, bh, 14, 14);
                    g2.setColor(ORANGE);
                    g2.setStroke(new BasicStroke(1.2f));
                    g2.drawRoundRect(12, y, bw, bh, 14, 14);
                    g2.setFont(SMALL_BOLD);
                    String s = "Awaiting signature";
                    g2.drawString(s, 12 + (bw - g2.getFontMetrics().stringWidth(s)) / 2, y + bh / 2 + 4);
                }
                g2.dispose();
            }
        }

        // ================= charts =================
        static class PriorityChart extends JPanel {
            private ArrayList<Area> data = new ArrayList<>();
            private int hover = -1;
            private double grow = 1.6; // bar growth animation progress (1.6 = finished)
            private javax.swing.Timer growTimer;
            java.util.function.IntConsumer onPick;

            PriorityChart() {
                setOpaque(false);
                addMouseMotionListener(new MouseAdapter() {
                    @Override
                    public void mouseMoved(MouseEvent e) {
                        int i = e.getY() / 62;
                        if (i >= data.size())
                            i = -1;
                        if (i != hover) {
                            hover = i;
                            setCursor(Cursor.getPredefinedCursor(i >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                            repaint();
                        }
                    }
                });
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        int i = e.getY() / 62;
                        if (i >= 0 && i < data.size() && onPick != null)
                            onPick.accept(i);
                    }

                    @Override
                    public void mouseExited(MouseEvent e) {
                        hover = -1;
                        repaint();
                    }
                });
            }

            Area at(int i) {
                return i >= 0 && i < data.size() ? data.get(i) : null;
            }

            /** Plays the "bars grow in one after another" animation. */
            void replay() {
                grow = 0;
                if (growTimer != null)
                    growTimer.stop();
                growTimer = new javax.swing.Timer(16, e -> {
                    grow += 0.035;
                    if (grow >= 1.6) {
                        grow = 1.6;
                        ((javax.swing.Timer) e.getSource()).stop();
                    }
                    repaint();
                });
                growTimer.start();
            }

            void setData(ArrayList<Area> d) {
                data = d;
                setPreferredSize(new Dimension(300, Math.max(120, d.size() * 62 + 8)));
                revalidate();
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int y = 4, rank = 1, w = getWidth();
                int barX = 250, tagW = 84, barW = Math.max(60, w - barX - tagW - 80);
                for (Area a : data) {
                    if (rank - 1 == hover) {
                        g2.setColor(new Color(0xF1F7F9));
                        g2.fillRoundRect(0, y - 2, w, 58, 14, 14);
                    }
                    Color lc = levelColor(a.getPriority());
                    g2.setColor(alpha(lc, 32));
                    g2.fillOval(2, y + 10, 30, 30);
                    g2.setColor(lc);
                    g2.setFont(BOLD);
                    String rk = "" + rank++;
                    g2.drawString(rk, 17 - g2.getFontMetrics().stringWidth(rk) / 2, y + 30);
                    g2.setColor(TEXT);
                    g2.setFont(new Font(FONT, Font.BOLD, 14));
                    g2.drawString(fit(a.getName(), g2, 190), 44, y + 24);
                    g2.setColor(MUTED);
                    g2.setFont(SMALL);
                    g2.drawString(String.format("%,d affected  |  severity %d", a.getAffected(), a.getSeverity()), 44,
                            y + 41);
                    g2.setFont(new Font(FONT, Font.PLAIN, 11));
                    g2.drawString(a.isLive() ? "Rain " + a.rainText() + "    River " + a.riverText()
                            : "Estimate (no live data)", barX, y + 48);
                    g2.setColor(new Color(0xE9EEF3));
                    g2.fillRoundRect(barX, y + 19, barW, 12, 12, 12);
                    double gr = easeOut(clamp01((grow - (rank - 2) * 0.07) / 0.6));
                    int fw = Math.max(4, (int) (barW * Math.min(100, a.getPriority()) / 100.0 * gr));
                    g2.setPaint(new GradientPaint(barX, 0, alpha(lc, 150), barX + fw, 0, lc));
                    g2.fillRoundRect(barX, y + 19, fw, 12, 12, 12);
                    g2.setPaint(null);
                    g2.setColor(TEXT);
                    g2.setFont(new Font(FONT, Font.BOLD, 15));
                    g2.drawString(String.format("%.1f", a.getPriority() * gr), barX + barW + 14, y + 31);
                    String lv = level(a.getPriority()).toUpperCase();
                    g2.setFont(new Font(FONT, Font.BOLD, 10));
                    int px = w - tagW + 4;
                    g2.setColor(alpha(lc, 30));
                    g2.fillRoundRect(px, y + 17, tagW - 8, 18, 18, 18);
                    g2.setColor(lc);
                    g2.drawString(lv, px + (tagW - 8 - g2.getFontMetrics().stringWidth(lv)) / 2, y + 30);
                    g2.setColor(ROW_LINE);
                    g2.drawLine(0, y + 54, w, y + 54);
                    y += 62;
                }
                g2.dispose();
            }
        }

        static String fit(String s, Graphics2D g, int w) {
            FontMetrics fm = g.getFontMetrics();
            while (s.length() > 3 && fm.stringWidth(s) > w)
                s = s.substring(0, s.length() - 2);
            return s;
        }

        static class DonutChart extends JPanel {
            private final ArrayList<String> names = new ArrayList<>();
            private final ArrayList<Integer> vals = new ArrayList<>();
            private int total;

            DonutChart() {
                setOpaque(false);
            }

            void setData(ArrayList<Area> areas) {
                names.clear();
                vals.clear();
                total = 0;
                ArrayList<Area> by = new ArrayList<>(areas);
                by.sort((p, q) -> Integer.compare(q.getAffected(), p.getAffected()));
                int others = 0;
                for (int i = 0; i < by.size(); i++) {
                    total += by.get(i).getAffected();
                    if (i < 5) {
                        names.add(by.get(i).getName());
                        vals.add(by.get(i).getAffected());
                    } else
                        others += by.get(i).getAffected();
                }
                if (others > 0) {
                    names.add("Others");
                    vals.add(others);
                }
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int d = Math.min(136, getHeight() - 8), x = 6, y = (getHeight() - d) / 2;
                if (total == 0) {
                    g2.setColor(MUTED);
                    g2.setFont(BASE);
                    g2.drawString("No people affected right now", x + 10, y + d / 2);
                    g2.dispose();
                    return;
                }
                double start = 90;
                int th = 20;
                g2.setStroke(new BasicStroke(th, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL));
                for (int i = 0; i < vals.size(); i++) {
                    double ext = -360.0 * vals.get(i) / total;
                    g2.setColor(PALETTE[i % PALETTE.length]);
                    g2.draw(new Arc2D.Double(x + th / 2.0, y + th / 2.0, d - th, d - th, start,
                            ext + (vals.size() > 1 ? 1.5 : 0), Arc2D.OPEN));
                    start += ext;
                }
                String tt = compact(total);
                g2.setColor(TEXT);
                g2.setFont(new Font(FONT, Font.BOLD, 19));
                g2.drawString(tt, x + d / 2 - g2.getFontMetrics().stringWidth(tt) / 2, y + d / 2 + 4);
                g2.setColor(MUTED);
                g2.setFont(SMALL);
                g2.drawString("affected", x + d / 2 - g2.getFontMetrics().stringWidth("affected") / 2, y + d / 2 + 20);
                int lx = x + d + 22, ly = getHeight() / 2 - vals.size() * 13 + 8;
                for (int i = 0; i < vals.size(); i++) {
                    g2.setColor(PALETTE[i % PALETTE.length]);
                    g2.fillRoundRect(lx, ly + i * 26 - 8, 10, 10, 4, 4);
                    g2.setColor(TEXT);
                    g2.setFont(SMALL);
                    g2.drawString(fit(names.get(i), g2, getWidth() - lx - 52), lx + 18, ly + i * 26 + 1);
                    String pc = String.format("%d%%", Math.round(100.0 * vals.get(i) / total));
                    g2.setColor(MUTED);
                    g2.setFont(SMALL_BOLD);
                    g2.drawString(pc, getWidth() - g2.getFontMetrics().stringWidth(pc) - 4, ly + i * 26 + 1);
                }
                g2.dispose();
            }
        }

        static class CoverageBars extends JPanel {
            private int[] stock = new int[3], need = new int[3];

            CoverageBars() {
                setOpaque(false);
            }

            void setData(int[] s, int[] n) {
                stock = s;
                need = n;
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), rowH = Math.max(52, Math.min(70, getHeight() / 3));
                ResourceType[] types = ResourceType.values();
                for (int i = 0; i < types.length; i++) {
                    int y = i * rowH + 4;
                    double cov = need[i] == 0 ? 1 : Math.min(1.0, (double) stock[i] / need[i]);
                    Color c = cov >= 1 ? GREEN : cov >= 0.5 ? ORANGE : RED;
                    g2.setColor(TEXT);
                    g2.setFont(BOLD);
                    g2.drawString(types[i].label(), 0, y + 14);
                    String st = String.format("%,d in stock", stock[i]);
                    g2.setColor(MUTED);
                    g2.setFont(SMALL);
                    g2.drawString(st, w - g2.getFontMetrics().stringWidth(st), y + 14);
                    g2.setColor(new Color(0xE9EEF3));
                    g2.fillRoundRect(0, y + 22, w, 10, 10, 10);
                    g2.setColor(c);
                    g2.fillRoundRect(0, y + 22, Math.max(10, (int) (w * cov)), 10, 10, 10);
                    g2.setColor(MUTED);
                    g2.setFont(SMALL);
                    g2.drawString(need[i] == 0 ? "No remaining need"
                            : String.format("Covers %d%% of remaining need (%,d)", Math.round(cov * 100), need[i]), 0,
                            y + 48);
                }
                g2.dispose();
            }
        }

        /**
         * Shows what the last "Allocate now" did: which resources, which mode, how much
         * of the stock was used.
         */
        static class AllocSummary extends JPanel {
            private AllocResult r;

            AllocSummary() {
                setOpaque(false);
                setPreferredSize(new Dimension(300, 34));
            }

            void setData(AllocResult r) {
                this.r = r;
                int n = 0;
                if (r != null)
                    for (boolean b : r.sel)
                        if (b)
                            n++;
                setPreferredSize(new Dimension(300, r == null ? 34 : 28 + n * 54));
                revalidate();
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth();
                if (r == null) {
                    g2.setColor(MUTED);
                    g2.setFont(BASE);
                    g2.drawString("Choose a resource and a mode above, then press Allocate now.", 0, 20);
                    g2.dispose();
                    return;
                }
                g2.setColor(MUTED);
                g2.setFont(SMALL);
                g2.drawString(fit(r.title(), g2, w), 0, 14);
                ResourceType[] ts = ResourceType.values();
                int y = 26;
                for (int i = 0; i < 3; i++) {
                    if (!r.sel[i])
                        continue;
                    Color c = PALETTE[i];
                    g2.setColor(TEXT);
                    g2.setFont(BOLD);
                    g2.drawString(ts[i].label(), 0, y + 12);
                    g2.setFont(SMALL);
                    String right = r.before[i] == 0 ? "no stock available"
                            : String.format("%,d of %,d allocated  |  %,d left", r.used[i], r.before[i], r.after[i]);
                    g2.setColor(MUTED);
                    g2.drawString(right, w - g2.getFontMetrics().stringWidth(right), y + 12);
                    g2.setColor(new Color(0xE9EEF3));
                    g2.fillRoundRect(0, y + 19, w, 10, 10, 10);
                    double frac = r.before[i] == 0 ? 0 : (double) r.used[i] / r.before[i];
                    g2.setColor(c);
                    g2.fillRoundRect(0, y + 19, Math.max(frac > 0 ? 10 : 0, (int) (w * frac)), 10, 10, 10);
                    long pct = r.need[i] == 0 ? 100 : Math.round(100.0 * r.used[i] / r.need[i]);
                    g2.setColor(MUTED);
                    g2.setFont(new Font(FONT, Font.PLAIN, 11));
                    g2.drawString(
                            String.format("Covers %d%% of the total need (%,d units across all areas)", pct, r.need[i]),
                            0, y + 45);
                    y += 54;
                }
                g2.dispose();
            }
        }

        /**
         * Detail strip for the selected area: key numbers, live rain/river data and
         * relief coverage bars.
         */
        static class AreaDetail extends JPanel {
            private Area a;

            AreaDetail() {
                setOpaque(false);
                setPreferredSize(new Dimension(300, 150));
            }

            void setArea(Area a) {
                this.a = a;
                repaint();
            }

            Area area() {
                return a;
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                int w = getWidth(), h = getHeight();
                if (a == null) {
                    g2.setColor(MUTED);
                    g2.setFont(BASE);
                    g2.drawString(
                            "Select an area in the table (or click a row on the Dashboard) to see its details here.", 0,
                            h / 2);
                    g2.dispose();
                    return;
                }
                Color lc = levelColor(a.getPriority());
                int z1 = 200, z3 = Math.max(230, (int) (w * 0.30)), z2x = z1 + 24, z2w = w - z1 - z3 - 48;
                // zone 1: name, level, score
                g2.setColor(TEXT);
                g2.setFont(new Font(FONT, Font.BOLD, 20));
                g2.drawString(fit(a.getName(), g2, z1 - 4), 0, 24);
                String lv = level(a.getPriority()).toUpperCase();
                g2.setFont(new Font(FONT, Font.BOLD, 10));
                int pw = g2.getFontMetrics().stringWidth(lv) + 22;
                g2.setColor(alpha(lc, 30));
                g2.fillRoundRect(0, 38, pw, 20, 20, 20);
                g2.setColor(lc);
                g2.fillOval(8, 45, 6, 6);
                g2.drawString(lv, 20, 52);
                g2.setFont(new Font(FONT, Font.BOLD, 34));
                g2.drawString(String.format("%.1f", a.getPriority()), 0, 104);
                g2.setColor(MUTED);
                g2.setFont(SMALL);
                g2.drawString("priority score", 0, 124);
                g2.setColor(LINE);
                g2.drawLine(z1 + 10, 0, z1 + 10, h - 20);
                // zone 2: key facts (2 columns x 4 rows)
                String[][] kv = {
                        { "Population", fmt(a.getPopulation()) }, { "People affected", fmt(a.getAffected()) },
                        { "Vulnerable", fmt(a.getVulnerable()) }, { "Severity", a.getSeverity() + " / 10" },
                        { "Rain past / next 3d", a.rainText() }, { "River vs normal", a.riverText() },
                        { "Skill needed", a.getNeededSkill() }, { "Volunteer", a.getAssignedVolunteer() }
                };
                int colW = z2w / 2;
                for (int i = 0; i < kv.length; i++) {
                    int x = z2x + (i / 4) * colW, y = 4 + (i % 4) * 36;
                    g2.setColor(MUTED);
                    g2.setFont(new Font(FONT, Font.PLAIN, 11));
                    g2.drawString(kv[i][0], x, y + 10);
                    g2.setColor(TEXT);
                    g2.setFont(BOLD);
                    g2.drawString(fit(kv[i][1], g2, colW - 12), x, y + 28);
                }
                int x3 = w - z3;
                g2.setColor(LINE);
                g2.drawLine(x3 - 14, 0, x3 - 14, h - 20);
                // zone 3: relief coverage
                g2.setColor(MUTED);
                g2.setFont(SMALL_BOLD);
                g2.drawString("RELIEF COVERAGE (on hand + given vs required)", x3, 10);
                ResourceType[] ts = ResourceType.values();
                for (int i = 0; i < 3; i++) {
                    int y = 22 + i * 40;
                    int req = a.required(ts[i]), got = a.have(ts[i]) + a.allocated(ts[i]);
                    double cov = req <= 0 ? 1 : Math.min(1.0, (double) got / req);
                    Color c = cov >= 0.99 ? GREEN : cov >= 0.5 ? ORANGE : RED;
                    g2.setColor(TEXT);
                    g2.setFont(BOLD);
                    g2.drawString(ts[i].label(), x3, y + 12);
                    String pc = Math.round(cov * 100) + "%";
                    g2.setColor(c);
                    g2.drawString(pc, w - g2.getFontMetrics().stringWidth(pc), y + 12);
                    g2.setColor(new Color(0xE9EEF3));
                    g2.fillRoundRect(x3, y + 19, z3, 8, 8, 8);
                    g2.setColor(c);
                    g2.fillRoundRect(x3, y + 19, Math.max(8, (int) (z3 * cov)), 8, 8, 8);
                }
                g2.dispose();
            }
        }

        // ================= tables =================
        static class StyledTable extends JTable {
            int hoverRow = -1;
            private final String placeholder;

            StyledTable(DefaultTableModel m, String placeholder) {
                super(m);
                this.placeholder = placeholder;
                setRowHeight(42);
                setShowGrid(false);
                setIntercellSpacing(new Dimension(0, 0));
                setFont(BASE);
                setForeground(TEXT);
                setBackground(CARD);
                setSelectionBackground(SEL);
                setSelectionForeground(TEXT);
                setFillsViewportHeight(true);
                setAutoCreateRowSorter(true);
                JTableHeader h = getTableHeader();
                h.setDefaultRenderer(new HeaderRenderer());
                h.setReorderingAllowed(false);
                h.setPreferredSize(new Dimension(0, 40));
                h.setBackground(CARD);
                setDefaultRenderer(Object.class, new CellRenderer());
                addMouseMotionListener(new MouseAdapter() {
                    @Override
                    public void mouseMoved(MouseEvent e) {
                        int r = rowAtPoint(e.getPoint());
                        if (r != hoverRow) {
                            hoverRow = r;
                            repaint();
                        }
                    }
                });
                addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseExited(MouseEvent e) {
                        hoverRow = -1;
                        repaint();
                    }
                });
            }

            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getRowCount() == 0) {
                    Graphics2D g2 = aa(g);
                    g2.setColor(new Color(0xA3AEBB));
                    g2.setFont(BASE);
                    g2.drawString(placeholder, (getWidth() - g2.getFontMetrics().stringWidth(placeholder)) / 2, 60);
                    g2.dispose();
                }
            }
        }

        static Color rowBg(JTable t, boolean sel, int r) {
            if (sel)
                return SEL;
            if (t instanceof StyledTable && ((StyledTable) t).hoverRow == r)
                return HOVER;
            return CARD;
        }

        static class HeaderRenderer extends DefaultTableCellRenderer {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, String.valueOf(v).toUpperCase(), false,
                        false, r, c);
                l.setOpaque(true);
                l.setBackground(new Color(0xF1F8FB));
                l.setForeground(new Color(0x3F6584));
                l.setFont(new Font(FONT, Font.BOLD, 11));
                l.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(0, 0, 2, 0, LINE),
                        new EmptyBorder(0, 14, 0, 8)));
                l.setHorizontalAlignment(SwingConstants.LEFT);
                return l;
            }
        }

        static class CellRenderer extends DefaultTableCellRenderer {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                String txt = v instanceof Integer ? String.format("%,d", (Integer) v) : String.valueOf(v);
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, txt, false, false, r, c);
                l.setOpaque(true);
                l.setBackground(rowBg(t, s, r));
                l.setForeground(TEXT);
                l.setFont(BASE);
                l.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(0, 0, 1, 0, ROW_LINE),
                        new EmptyBorder(0, 14, 0, 8)));
                l.setHorizontalAlignment(SwingConstants.LEFT);
                return l;
            }
        }

        static class PriorityTextRenderer extends CellRenderer {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t,
                        v instanceof Number && !(v instanceof Integer)
                                ? String.format("%.1f", ((Number) v).doubleValue())
                                : v,
                        s, f, r, c);
                if (v instanceof Double) {
                    comp.setForeground(levelColor((Double) v));
                    comp.setFont(BOLD);
                }
                return comp;
            }
        }

        /**
         * Allocation cells: "-" = resource not part of this run, 0 = nothing given, +N
         * = units given (green).
         */
        static class AllocCellRenderer extends CellRenderer {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                int n = v instanceof Integer ? (Integer) v : 0;
                String txt = n < 0 ? "-" : n == 0 ? "0" : "+" + String.format("%,d", n);
                Component comp = super.getTableCellRendererComponent(t, txt, s, f, r, c);
                comp.setForeground(n > 0 ? GREEN : MUTED);
                comp.setFont(n > 0 ? BOLD : BASE);
                return comp;
            }
        }

        static class PillRenderer extends JPanel implements TableCellRenderer {
            private String text = "";
            private Color bg = CARD;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                text = String.valueOf(v);
                bg = rowBg(t, s, r);
                return this;
            }

            static Color pill(String s) {
                String x = s.toLowerCase();
                if (x.equals("critical"))
                    return RED;
                if (x.equals("high") || x.equals("pending") || x.equals("not created"))
                    return ORANGE;
                if (x.equals("moderate") || x.equals("received") || x.equals("available") || x.equals("created"))
                    return GREEN;
                if (x.startsWith("to "))
                    return BLUE;
                return MUTED;
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(bg);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(ROW_LINE);
                g2.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
                Color c = pill(text);
                g2.setFont(SMALL_BOLD);
                String shown = fit(text, g2, getWidth() - 46);
                int tw = g2.getFontMetrics().stringWidth(shown), h = 24, y = (getHeight() - h) / 2;
                g2.setColor(alpha(c, 30));
                g2.fillRoundRect(12, y, tw + 26, h, h, h);
                g2.setColor(c);
                g2.fillOval(20, y + h / 2 - 3, 6, 6);
                g2.drawString(shown, 32, y + h / 2 + 4);
                g2.dispose();
            }
        }

        static class PriorityBarRenderer extends JPanel implements TableCellRenderer {
            private double value;
            private Color bg = CARD;

            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                value = v instanceof Number ? ((Number) v).doubleValue() : 0;
                bg = rowBg(t, s, r);
                return this;
            }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = aa(g);
                g2.setColor(bg);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(ROW_LINE);
                g2.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
                int barW = Math.max(30, getWidth() - 80), y = getHeight() / 2 - 4;
                g2.setColor(new Color(0xE9EEF3));
                g2.fillRoundRect(14, y, barW, 8, 8, 8);
                g2.setColor(levelColor(value));
                g2.fillRoundRect(14, y, Math.max(8, (int) (barW * Math.min(100, value) / 100.0)), 8, 8, 8);
                g2.setColor(TEXT);
                g2.setFont(BOLD);
                g2.drawString(String.format("%.1f", value), 14 + barW + 10, getHeight() / 2 + 5);
                g2.dispose();
            }
        }

        // ================= welcome animation =================
        /**
         * Welcome animation: waves rise, bubbles float, the logo pops in, the title
         * types in.
         */
        static class WelcomeSplash extends JWindow {
            private static final double DUR = 5.4;
            private static final int SW = 780, SH = 470;
            private static final String TITLE = APP_NAME;
            private static final int WHITE_LETTERS = 24; // "Flood Victim Rescue and " is white, the rest is coloured
            private static final Color[] LETTER = { new Color(0x5EEAD4), new Color(0x4FD1E8), new Color(0x6AA8FF),
                    new Color(0x9D8BFF), new Color(0xFF8FC7) };
            private final long t0 = System.nanoTime();
            private final javax.swing.Timer timer;
            private final Runnable onDone;
            private boolean done;
            private final double[][] bubbles = new double[48][5];

            WelcomeSplash(Runnable onDone) {
                this.onDone = onDone;
                java.util.Random rnd = new java.util.Random(11);
                for (double[] b : bubbles) {
                    b[0] = rnd.nextDouble();
                    b[1] = rnd.nextDouble();
                    b[2] = 0.03 + rnd.nextDouble() * 0.07;
                    b[3] = 2 + rnd.nextDouble() * 7;
                    b[4] = rnd.nextDouble() * 6.28;
                }
                setSize(SW, SH);
                setLocationRelativeTo(null);
                setAlwaysOnTop(true);
                try {
                    setShape(new RoundRectangle2D.Double(0, 0, SW, SH, 36, 36));
                } catch (Exception ignored) {
                }
                Scene scene = new Scene();
                scene.setOpaque(true);
                scene.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                scene.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        finish();
                    }
                });
                setContentPane(scene);
                timer = new javax.swing.Timer(16, e -> tick());
            }

            void start() {
                setVisible(true);
                timer.start();
            }

            private double now() {
                return (System.nanoTime() - t0) / 1e9 * 2.0; // plays 2x faster (about 2.7 seconds)
            }

            private void tick() {
                double t = now();
                if (t > DUR - 0.5) {
                    try {
                        setOpacity((float) Math.max(0.02, (DUR - t) / 0.5));
                    } catch (Exception ignored) {
                    }
                }
                repaint();
                if (t >= DUR)
                    finish();
            }

            private void finish() {
                if (done)
                    return;
                done = true;
                timer.stop();
                try {
                    onDone.run();
                } finally {
                    dispose();
                }
            }

            private static double c01(double x) {
                return Math.max(0, Math.min(1, x));
            }

            private static double eoc(double x) {
                x = c01(x);
                return 1 - Math.pow(1 - x, 3);
            }

            private static double eob(double x) {
                x = c01(x);
                double c1 = 1.70158, c3 = c1 + 1;
                return 1 + c3 * Math.pow(x - 1, 3) + c1 * Math.pow(x - 1, 2);
            }

            private static void spaced(Graphics2D g, String s, double cx, double y, double sp, Color c) {
                FontMetrics fm = g.getFontMetrics();
                double total = -sp;
                for (char ch : s.toCharArray())
                    total += fm.charWidth(ch) + sp;
                double x = cx - total / 2;
                g.setColor(c);
                for (char ch : s.toCharArray()) {
                    g.drawString(String.valueOf(ch), (float) x, (float) y);
                    x += fm.charWidth(ch) + sp;
                }
            }

            private class Scene extends JComponent {
                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = aa(g0);
                    int W = getWidth(), H = getHeight();
                    double t = now(), prog = c01(t / (DUR - 0.4));
                    double pulse = 0.5 + 0.5 * Math.sin(t * 0.8);

                    // animated colour-shifting background
                    g.setPaint(new GradientPaint(0, 0, mixC(new Color(0x061B30), new Color(0x151B52), pulse),
                            W, H, mixC(new Color(0x0A6B7E), new Color(0x7B3FA3), pulse)));
                    g.fillRect(0, 0, W, H);
                    orb(g, W * (0.20 + 0.06 * Math.sin(t * 0.7)), H * (0.30 + 0.05 * Math.cos(t * 0.5)), 270,
                            new Color(0x19D3C5), 80);
                    orb(g, W * (0.82 + 0.05 * Math.cos(t * 0.6)), H * (0.25 + 0.06 * Math.sin(t * 0.8)), 250,
                            new Color(0xFF6B9D), 70);
                    orb(g, W * (0.60 + 0.07 * Math.sin(t * 0.4)), H * 0.90, 320, new Color(0xFFC857), 46);

                    // soft light rays sweeping across the scene
                    g.setStroke(new BasicStroke(26f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                    for (int k = 0; k < 4; k++) {
                        double rx = ((t * 38 + k * 210) % (W + 300)) - 150;
                        g.setColor(new Color(255, 255, 255, 9));
                        g.draw(new Line2D.Double(rx, -20, rx - 160, H + 20));
                    }

                    // floating bubbles
                    g.setStroke(new BasicStroke(1.2f));
                    for (double[] b : bubbles) {
                        double y = (((b[1] - t * b[2]) % 1) + 1) % 1;
                        double x = W * (b[0] + 0.012 * Math.sin(t * 1.3 + b[4])), r = b[3];
                        int al = (int) (95 * (0.25 + 0.75 * (1 - y)));
                        g.setColor(new Color(255, 255, 255, al / 3));
                        g.fill(new Ellipse2D.Double(x - r, H * y - r, 2 * r, 2 * r));
                        g.setColor(new Color(255, 255, 255, al));
                        g.draw(new Ellipse2D.Double(x - r, H * y - r, 2 * r, 2 * r));
                    }

                    // ripple rings + logo
                    double cx = W / 2.0, cy = 138;
                    double ringVis = eoc((t - 0.5) / 0.8);
                    g.setStroke(new BasicStroke(2f));
                    for (int k = 0; k < 3; k++) {
                        double ph = (t * 0.45 + k / 3.0) % 1, rad = 54 + ph * 120;
                        g.setColor(new Color(94, 234, 212, (int) ((1 - ph) * 115 * ringVis)));
                        g.draw(new Ellipse2D.Double(cx - rad, cy - rad, 2 * rad, 2 * rad));
                    }
                    double sc = eob((t - 0.15) / 0.85);
                    if (sc > 0.01) {
                        double s = 104 * sc;
                        orb(g, cx, cy, 115 * sc, new Color(0x19D3C5), 95);
                        Graphics2D lg = (Graphics2D) g.create();
                        lg.translate(cx, cy + 3 * Math.sin(t * 1.6));
                        lg.rotate(Math.sin(t * 0.9) * 0.05);
                        lg.setPaint(new GradientPaint(-52, -52, new Color(0x2ED8D0), 52, 52, new Color(0x7C5CBF)));
                        lg.fill(new RoundRectangle2D.Double(-s / 2, -s / 2, s, s, s * 0.32, s * 0.32));
                        icon(lg, 7, 0, 0, 60 * sc, Color.WHITE);
                        lg.dispose();
                    }

                    // orbiting sparkles + spinning arc around the logo
                    if (sc > 0.5) {
                        double fade = c01((sc - 0.5) / 0.5);
                        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g.setColor(new Color(255, 255, 255, (int) (120 * fade)));
                        g.draw(new Arc2D.Double(cx - 76, cy - 76, 152, 152, -t * 110, 70, Arc2D.OPEN));
                        g.setColor(new Color(255, 200, 87, (int) (150 * fade)));
                        g.draw(new Arc2D.Double(cx - 76, cy - 76, 152, 152, -t * 110 + 180, 40, Arc2D.OPEN));
                        for (int k = 0; k < 6; k++) {
                            double ang = t * 1.1 + k * Math.PI / 3, rr = 70 + 5 * Math.sin(t * 2 + k);
                            double px = cx + Math.cos(ang) * rr, py = cy + Math.sin(ang) * rr;
                            Color sc2 = LETTER[k % LETTER.length];
                            orb(g, px, py, 12, sc2, (int) (120 * fade));
                            g.setColor(new Color(255, 255, 255, (int) (230 * fade)));
                            g.fill(new Ellipse2D.Double(px - 2.5, py - 2.5, 5, 5));
                        }
                    }

                    // "WELCOME TO"
                    double a1 = eoc((t - 0.95) / 0.6);
                    if (a1 > 0) {
                        g.setFont(new Font(FONT, Font.BOLD, 15));
                        spaced(g, "WELCOME TO", cx, 236 + (1 - a1) * 10, 7, new Color(190, 235, 245, (int) (255 * a1)));
                    }

                    // title typed in letter by letter (single line, sized to fit the splash)
                    Font tf = new Font(FONT, Font.BOLD, 32);
                    g.setFont(tf);
                    FontMetrics fm = g.getFontMetrics();
                    double tx = cx - fm.stringWidth(TITLE) / 2.0, ty = 300;
                    if (t > 1.2)
                        orb(g, cx, ty - 12, 260, new Color(0x19D3C5), (int) (48 * eoc((t - 1.2) / 1.0)));
                    g.setFont(tf);
                    for (int i = 0; i < TITLE.length(); i++) {
                        double a = eoc((t - 1.25 - i * 0.04) / 0.4);
                        if (a <= 0)
                            continue;
                        double x = tx + fm.stringWidth(TITLE.substring(0, i));
                        Color base = i < WHITE_LETTERS ? Color.WHITE : LETTER[(i - WHITE_LETTERS) % LETTER.length];
                        g.setColor(alpha(base, (int) (255 * a)));
                        g.drawString(String.valueOf(TITLE.charAt(i)), (float) x, (float) (ty + (1 - a) * 22));
                    }

                    // subtitle
                    double a2 = eoc((t - 2.9) / 0.7);
                    if (a2 > 0) {
                        g.setFont(new Font(FONT, Font.PLAIN, 15));
                        String sub = "Intelligent Flood Relief Allocation & Resource Management";
                        g.setColor(new Color(214, 238, 246, (int) (235 * a2)));
                        g.drawString(sub, (float) (cx - g.getFontMetrics().stringWidth(sub) / 2.0),
                                (float) (338 + (1 - a2) * 10));
                    }

                    // feature chips
                    String[] chips = { "Live flood data", "Smart allocation", "Signed relief", "PDF reports" };
                    Color[] cc = { new Color(0x2FD4C8), new Color(0xFFC857), new Color(0xFF7FB0), new Color(0x8FA8FF) };
                    g.setFont(new Font(FONT, Font.BOLD, 12));
                    FontMetrics cf = g.getFontMetrics();
                    double total = 10.0 * (chips.length - 1);
                    for (String c : chips)
                        total += cf.stringWidth(c) + 34;
                    double px = cx - total / 2;
                    for (int i = 0; i < chips.length; i++) {
                        double w = cf.stringWidth(chips[i]) + 34, a = eoc((t - 3.2 - i * 0.18) / 0.5);
                        if (a > 0) {
                            double y = 354 + (1 - a) * 12;
                            g.setColor(alpha(cc[i], (int) (45 * a)));
                            g.fill(new RoundRectangle2D.Double(px, y, w, 26, 26, 26));
                            g.setColor(alpha(cc[i], (int) (170 * a)));
                            g.setStroke(new BasicStroke(1.2f));
                            g.draw(new RoundRectangle2D.Double(px, y, w, 26, 26, 26));
                            g.setColor(alpha(cc[i], (int) (255 * a)));
                            g.fill(new Ellipse2D.Double(px + 11, y + 10, 6, 6));
                            g.setColor(new Color(255, 255, 255, (int) (240 * a)));
                            g.drawString(chips[i], (float) (px + 23), (float) (y + 17));
                        }
                        px += w + 10;
                    }

                    // rising water
                    double lvl = H - 44 - 14 * eoc(t / (DUR - 0.5));
                    waves(g, 0, W, H, (int) lvl, t * 1.6,
                            new Color[] { new Color(25, 211, 197, 70), new Color(79, 140, 255, 82),
                                    new Color(176, 124, 255, 98) },
                            1.8);

                    // progress bar + status
                    int bw = 360, bx = (W - bw) / 2, by = H - 30;
                    g.setColor(new Color(0, 0, 0, 80));
                    g.fillRoundRect(bx, by, bw, 8, 8, 8);
                    int fw = (int) (bw * prog);
                    if (fw > 0) {
                        g.setPaint(new GradientPaint(bx, 0, new Color(0x2FD4C8), bx + bw, 0, new Color(0xFF7FB0)));
                        g.fillRoundRect(bx, by, Math.max(8, fw), 8, 8, 8);
                    }
                    String msg = prog < 0.3 ? "Connecting to live flood data..."
                            : prog < 0.6 ? "Preparing relief resources..."
                                    : prog < 0.88 ? "Assigning volunteers..." : "Ready. Welcome!";
                    g.setFont(new Font(FONT, Font.PLAIN, 12));
                    g.setColor(new Color(255, 255, 255, 215));
                    g.drawString(msg, (float) (cx - g.getFontMetrics().stringWidth(msg) / 2.0), by - 8);
                    g.setColor(new Color(255, 255, 255, 120));
                    g.drawString("Click to skip", W - 98, 28);
                    g.dispose();
                }
            }
        }

        // ================= launch =================
        static void launch() {
            System.setProperty("awt.useSystemAAFontSettings", "on");
            System.setProperty("swing.aatext", "true");
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            for (String k : new String[] { "Label.font", "Button.font", "ComboBox.font", "TextField.font", "Table.font",
                    "OptionPane.messageFont", "OptionPane.buttonFont" })
                UIManager.put(k, BASE);
            SwingUtilities.invokeLater(() -> {
                ReliefNetworkSystem sys = new ReliefNetworkSystem();
                sys.setDataFile(new File("data", "floodaid_gui.dat"));
                sys.setupRegion();
                new WelcomeSplash(() -> showLogin(sys)).start(); // welcome animation -> login
            });
        }

        static void showLogin(ReliefNetworkSystem sys) {
            new LoginFrame(sys).setVisible(true);
        }
    }

    // =====================================================================================
    // ROUTE MAP: real road distances (OSRM / OpenStreetMap) + interactive
    // Bangladesh map
    // =====================================================================================

    /**
     * Real road distance + route geometry between two places, found automatically
     * (no API key needed):
     * OSRM road network, with OpenStreetMap Nominatim to find places by name.
     * Results are cached in memory and in
     * data/routes_cache.txt, so the next start is instant. Without internet an
     * estimate (air distance x 1.35) is used.
     */
    static class GeoRoutes {
        static class Route {
            double km, minutes;
            String source;
            double[][] path; // {lat, lon} points (null when unknown)
        }

        private static final java.util.concurrent.ConcurrentHashMap<String, Route> CACHE = new java.util.concurrent.ConcurrentHashMap<>();
        static volatile long lastFail = 0;

        /**
         * Coordinates {lat, lon} of a monitored district or a volunteer hub city (null
         * if unknown).
         */
        static double[] coord(String name) {
            if (name == null)
                return null;
            String n = name.trim().toLowerCase();
            for (Place p : LiveFeed.PLACES) {
                String pn = p.name.toLowerCase();
                if (n.equals(pn) || n.startsWith(pn + " "))
                    return new double[] { p.lat, p.lon };
            }
            for (Object[] h : LiveFeed.HUBS) {
                String pn = ((String) h[0]).toLowerCase();
                if (n.equals(pn) || n.startsWith(pn + " "))
                    return new double[] { (Double) h[1], (Double) h[2] };
            }
            return null;
        }

        private static final java.util.concurrent.ConcurrentHashMap<String, double[]> GEO = new java.util.concurrent.ConcurrentHashMap<>();
        private static final File CACHE_FILE = new File("data", "routes_cache.txt");

        static {
            try {
                if (CACHE_FILE.exists())
                    for (String line : java.nio.file.Files.readAllLines(CACHE_FILE.toPath(), StandardCharsets.UTF_8)) {
                        String[] f = line.split("\t", -1);
                        if (f[0].equals("G") && f.length >= 4)
                            GEO.put(f[1], new double[] { Double.parseDouble(f[2]), Double.parseDouble(f[3]) });
                        else if (f[0].equals("R") && f.length >= 6) {
                            Route r = new Route();
                            r.km = Double.parseDouble(f[2]);
                            r.minutes = Double.parseDouble(f[3]);
                            r.source = f[4];
                            if (!f[5].isEmpty()) {
                                String[] pts = f[5].split(";");
                                r.path = new double[pts.length][];
                                for (int i = 0; i < pts.length; i++) {
                                    String[] xy = pts[i].split(",");
                                    r.path[i] = new double[] { Double.parseDouble(xy[0]), Double.parseDouble(xy[1]) };
                                }
                            }
                            CACHE.put(f[1], r);
                        }
                    }
            } catch (Exception ignored) {
            }
        }

        static synchronized void persist() {
            try {
                ArrayList<String> lines = new ArrayList<>();
                for (java.util.Map.Entry<String, double[]> e : GEO.entrySet())
                    lines.add("G\t" + e.getKey().replace('\t', ' ') + "\t" + e.getValue()[0] + "\t" + e.getValue()[1]);
                for (java.util.Map.Entry<String, Route> e : CACHE.entrySet()) {
                    Route r = e.getValue();
                    StringBuilder sb = new StringBuilder();
                    if (r.path != null)
                        for (double[] q : r.path)
                            sb.append(String.format(Locale.ROOT, "%.5f,%.5f;", q[0], q[1]));
                    lines.add("R\t" + e.getKey() + "\t" + r.km + "\t" + r.minutes + "\t" + r.source + "\t" + sb);
                }
                CACHE_FILE.getParentFile().mkdirs();
                java.nio.file.Files.write(CACHE_FILE.toPath(), lines, StandardCharsets.UTF_8);
            } catch (Exception ignored) {
            }
        }

        /**
         * Known place or an already geocoded place. Never blocks (safe on the UI
         * thread).
         */
        static double[] coordCached(String name) {
            if (name == null)
                return null;
            double[] k = coord(name);
            return k != null ? k : GEO.get(name.trim().toLowerCase());
        }

        private static double[] pair(String json, String regex) {
            Matcher m = Pattern.compile(regex, Pattern.DOTALL).matcher(json);
            if (!m.find())
                return null;
            try {
                return new double[] { Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)) };
            } catch (Exception e) {
                return null;
            }
        }

        private static boolean inBangladesh(double[] c) {
            return c != null && c[0] > 20.3 && c[0] < 26.9 && c[1] > 87.8 && c[1] < 92.9;
        }

        /**
         * Blocking place search (call from a background thread): known places first,
         * then OpenStreetMap
         * Nominatim (free, no key). Returns {lat, lon} or null.
         */
        static double[] locate(String name) {
            if (name == null || name.isBlank())
                return null;
            double[] c = coordCached(name);
            if (c != null)
                return c;
            String q = name.trim();
            try {
                if (!inBangladesh(c)) {
                    String json = LiveFeed
                            .getFast("https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=bd&q="
                                    + java.net.URLEncoder.encode(q + ", Bangladesh", "UTF-8"));
                    c = pair(json, "\"lat\"\\s*:\\s*\"(-?[0-9.]+)\"\\s*,\\s*\"lon\"\\s*:\\s*\"(-?[0-9.]+)\"");
                }
            } catch (Exception e) {
                lastFail = System.currentTimeMillis();
                return null;
            }
            if (!inBangladesh(c))
                return null;
            GEO.put(q.toLowerCase(), c);
            persist();
            return c;
        }

        static String key(double[] a, double[] b) {
            return String.format(Locale.ROOT, "%.3f,%.3f|%.3f,%.3f", a[0], a[1], b[0], b[1]);
        }

        /**
         * Already downloaded real route, or null. Never blocks (safe to call on the UI
         * thread).
         */
        static Route cached(double[] a, double[] b) {
            return CACHE.get(key(a, b));
        }

        static void clearCache() {
            CACHE.clear();
            lastFail = 0;
            persist();
        }

        static double air(double[] a, double[] b) {
            double dLa = Math.toRadians(b[0] - a[0]), dLo = Math.toRadians(b[1] - a[1]);
            double x = Math.sin(dLa / 2) * Math.sin(dLa / 2) + Math.cos(Math.toRadians(a[0]))
                    * Math.cos(Math.toRadians(b[0])) * Math.sin(dLo / 2) * Math.sin(dLo / 2);
            return 6371 * 2 * Math.atan2(Math.sqrt(x), Math.sqrt(1 - x));
        }

        static Route estimate(double[] a, double[] b) {
            Route r = new Route();
            r.km = air(a, b) < 0.5 ? 0 : 1.35 * air(a, b);
            r.minutes = r.km / 45.0 * 60;
            r.source = r.km == 0 ? "Same place" : "Estimate (no internet)";
            return r;
        }

        /** Blocking download. Call from a background thread. */
        static Route fetch(double[] a, double[] b) {
            Route c = cached(a, b);
            if (c != null)
                return c;
            if (air(a, b) < 0.5)
                return estimate(a, b);
            Route r = osrm(a, b);
            if (r == null) {
                lastFail = System.currentTimeMillis();
                return estimate(a, b);
            }
            CACHE.put(key(a, b), r);
            persist();
            return r;
        }

        private static String find(String json, String regex) {
            Matcher m = Pattern.compile(regex, Pattern.DOTALL).matcher(json);
            return m.find() ? m.group(1) : null;
        }

        private static Route osrm(double[] a, double[] b) {
            try {
                String json = LiveFeed.getFast(String.format(Locale.ROOT,
                        "https://router.project-osrm.org/route/v1/driving/%.5f,%.5f;%.5f,%.5f?overview=simplified&geometries=polyline",
                        a[1], a[0], b[1], b[0]));
                if (!json.contains("\"Ok\""))
                    return null;
                String dist = find(json, "\"distance\"\\s*:\\s*([0-9.]+)");
                String dur = find(json, "\"duration\"\\s*:\\s*([0-9.]+)");
                String poly = find(json, "\"geometry\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
                if (dist == null)
                    return null;
                Route r = new Route();
                r.km = Double.parseDouble(dist) / 1000.0;
                r.minutes = dur == null ? r.km / 45 * 60 : Double.parseDouble(dur) / 60.0;
                r.source = "OSRM road network";
                if (poly != null)
                    r.path = decode(poly.replace("\\\\", "\\"));
                return r;
            } catch (Exception e) {
                return null;
            }
        }

        /** OSRM encoded polyline (precision 5). */
        static double[][] decode(String s) {
            ArrayList<double[]> out = new ArrayList<>();
            int i = 0, lat = 0, lon = 0;
            while (i < s.length()) {
                for (int k = 0; k < 2; k++) {
                    int shift = 0, res = 0, b;
                    do {
                        b = s.charAt(i++) - 63;
                        res |= (b & 0x1f) << shift;
                        shift += 5;
                    } while (b >= 0x20 && i < s.length());
                    int d = (res & 1) != 0 ? ~(res >> 1) : (res >> 1);
                    if (k == 0)
                        lat += d;
                    else
                        lon += d;
                }
                out.add(new double[] { lat / 1e5, lon / 1e5 });
            }
            return out.toArray(new double[0][]);
        }

        static String time(double minutes) {
            int m = (int) Math.round(minutes);
            return m < 60 ? m + " min" : (m / 60) + " h " + String.format("%02d", m % 60) + " min";
        }

        /**
         * Opens the route in Google Maps in the browser (just a link, no key needed).
         */
        static void openGoogleMaps(double[] a, double[] b) throws Exception {
            String url = String.format(Locale.ROOT,
                    "https://www.google.com/maps/dir/?api=1&origin=%.5f,%.5f&destination=%.5f,%.5f&travelmode=driving",
                    a[0], a[1], b[0], b[1]);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
                Desktop.getDesktop().browse(new URI(url));
            else
                throw new IOException("Cannot open the browser here");
        }
    }

    /** Fixed light palette used by the route map. */
    enum MapTheme {
        LIGHT("Light", 0xDCEFF8, 0xBFE0F0, 0xFFFFFF, 0xE8F3EA, 0x5E9E94, 0x16202C, 0x5B6B7C, false);

        final String label;
        final Color water1, water2, land1, land2, border, ink, mute;
        final boolean darkPanel;

        MapTheme(String label, int w1, int w2, int l1, int l2, int b, int ink, int mute, boolean darkPanel) {
            this.label = label;
            this.water1 = new Color(w1);
            this.water2 = new Color(w2);
            this.land1 = new Color(l1);
            this.land2 = new Color(l2);
            this.border = new Color(b);
            this.ink = new Color(ink);
            this.mute = new Color(mute);
            this.darkPanel = darkPanel;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** One volunteer -> area assignment shown on the map. */
    static class Asg {
        String vol, skill, from, to;
        double[] a, b;
        Color color;
        GeoRoutes.Route route, est;

        GeoRoutes.Route r() {
            if (route != null)
                return route;
            if (est == null)
                est = GeoRoutes.estimate(a, b);
            return est;
        }
    }

    /**
     * Interactive Bangladesh map: zoom (wheel), pan (drag), hover tooltips, click a
     * route for details.
     */
    static class MapCanvas extends JComponent {
        // rough outline of Bangladesh {lon, lat}
        static final double[][] BD = { { 88.08, 26.20 }, { 88.35, 26.48 }, { 88.68, 26.45 }, { 88.95, 26.25 },
                { 89.35, 26.00 }, { 89.70, 26.22 }, { 89.85, 25.75 }, { 89.85, 25.30 }, { 90.30, 25.17 },
                { 90.70, 25.15 }, { 91.20, 25.17 }, { 91.65, 25.14 }, { 92.00, 25.10 }, { 92.25, 24.92 },
                { 92.10, 24.50 }, { 92.30, 24.20 }, { 91.95, 24.10 }, { 91.80, 23.70 }, { 91.70, 23.30 },
                { 91.45, 23.05 }, { 91.60, 22.60 }, { 92.00, 22.20 }, { 92.20, 21.75 }, { 92.35, 21.15 },
                { 92.34, 20.75 }, { 92.20, 21.30 }, { 91.95, 21.90 }, { 91.80, 22.35 }, { 91.40, 22.55 },
                { 91.05, 22.20 }, { 90.60, 22.05 }, { 90.10, 21.85 }, { 89.60, 21.80 }, { 89.20, 21.70 },
                { 89.05, 22.10 }, { 89.00, 22.50 }, { 88.90, 22.95 }, { 88.70, 23.30 }, { 88.45, 23.60 },
                { 88.20, 23.95 }, { 88.15, 24.35 }, { 88.45, 24.45 }, { 88.30, 24.70 }, { 88.15, 25.05 },
                { 88.45, 25.30 }, { 88.60, 25.70 }, { 88.30, 25.95 } };
        static final double LON0 = 87.9, LON1 = 92.7, LAT0 = 20.5, LAT1 = 26.7;
        static final double COSL = Math.cos(Math.toRadians(23.7));
        private static final int TILE_SIZE = 256, MAX_CACHED_TILES = 512;
        private static final java.net.http.HttpClient TILE_CLIENT = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build();
        private static final ExecutorService TILE_LOADER = Executors.newFixedThreadPool(3, task -> {
            Thread thread = new Thread(task, "floodaid-osm-tiles");
            thread.setDaemon(true);
            return thread;
        });
        private static final java.util.concurrent.ConcurrentHashMap<String, java.awt.image.BufferedImage> TILE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.concurrent.ConcurrentHashMap<String, Long> TILE_FAILED = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Set<String> TILE_LOADING = java.util.concurrent.ConcurrentHashMap.newKeySet();

        private static final MapTheme THEME = MapTheme.LIGHT;
        boolean roads = false;
        String status = "";
        private volatile boolean tileLoadFailed;
        private double zoom = 1, panX = 0, panY = 0, t = 0;
        private final ArrayList<Asg> data = new ArrayList<>();
        private int sel = -1;
        private final ArrayList<Rectangle2D.Double> legendRects = new ArrayList<>(), pillRects = new ArrayList<>();
        private final ArrayList<ArrayList<Point2D.Double>> lastPts = new ArrayList<>();
        private final ArrayList<double[]> routeLengths = new ArrayList<>();
        private final ArrayList<Path2D> routePaths = new ArrayList<>();
        private boolean geometryDirty = true;
        private Point drag;
        private boolean moved;

        MapCanvas() {
            setOpaque(false);
            setPreferredSize(new Dimension(600, 400));
            ToolTipManager.sharedInstance().registerComponent(this);
            new javax.swing.Timer(80, e -> {
                if (!isShowing() || data.isEmpty())
                    return;
                t += 0.08;
                repaint();
            }).start();
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    drag = e.getPoint();
                    moved = false;
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (drag == null)
                        return;
                    panX += e.getX() - drag.x;
                    panY += e.getY() - drag.y;
                    drag = e.getPoint();
                    moved = true;
                    geometryDirty = true;
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!moved) {
                        if (e.getClickCount() >= 2)
                            zoomAt(1.8, e.getX(), e.getY());
                        else {
                            sel = pick(e.getPoint());
                            repaint();
                        }
                    }
                    drag = null;
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    boolean hand = pick(e.getPoint()) >= 0;
                    setCursor(Cursor.getPredefinedCursor(hand ? Cursor.HAND_CURSOR : Cursor.MOVE_CURSOR));
                }

                @Override
                public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                    double r = e.getPreciseWheelRotation(); // works for mouse wheels AND touchpads
                    if (r != 0)
                        zoomAt(Math.pow(1.25, -r), e.getX(), e.getY());
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
            addMouseWheelListener(ma);
        }

        /** Zooms by factor f around the screen point (mx, my). */
        void zoomAt(double f, double mx, double my) {
            double nz = Math.max(0.8, Math.min(16, zoom * f));
            f = nz / zoom;
            double cx = getWidth() / 2.0, cy = getHeight() / 2.0;
            panX = mx - cx - (mx - panX - cx) * f;
            panY = my - cy - (my - panY - cy) * f;
            zoom = nz;
            geometryDirty = true;
            repaint();
        }

        void resetView() {
            zoom = 1;
            panX = 0;
            panY = 0;
            geometryDirty = true;
            repaint();
        }

        Asg selected() {
            return sel >= 0 && sel < data.size() ? data.get(sel) : null;
        }

        Asg first() {
            return data.isEmpty() ? null : data.get(0);
        }

        void select(String vol) {
            for (int i = 0; i < data.size(); i++)
                if (data.get(i).vol.equals(vol))
                    sel = i;
            repaint();
        }

        void setData(ArrayList<Asg> list) {
            String keep = selected() == null ? null : selected().vol;
            data.clear();
            data.addAll(list);
            sel = -1;
            for (int i = 0; i < data.size(); i++)
                if (data.get(i).vol.equals(keep))
                    sel = i;
            geometryDirty = true;
            repaint();
        }

        // ---- projection ----
        private double k() {
            return Math.min((getWidth() - 40) / ((LON1 - LON0) * COSL), (getHeight() - 26) / (LAT1 - LAT0));
        }

        Point2D.Double p(double lat, double lon) {
            double K = k(), w = (LON1 - LON0) * COSL * K, h = (LAT1 - LAT0) * K;
            double ox = Math.max((getWidth() - w) / 2, Math.min(getWidth() - w - 12, 420)); // keep clear of the legend
            double bx = ox + (lon - LON0) * COSL * K, by = (getHeight() - h) / 2 + (LAT1 - lat) * K;
            double cx = getWidth() / 2.0, cy = getHeight() / 2.0;
            return new Point2D.Double(cx + (bx - cx) * zoom + panX, cy + (by - cy) * zoom + panY);
        }

        private Point2D.Double geoAt(double sx, double sy) {
            double K = k(), w = (LON1 - LON0) * COSL * K, h = (LAT1 - LAT0) * K;
            double ox = Math.max((getWidth() - w) / 2, Math.min(getWidth() - w - 12, 420));
            double cx = getWidth() / 2.0, cy = getHeight() / 2.0;
            double bx = cx + (sx - cx - panX) / zoom, by = cy + (sy - cy - panY) / zoom;
            double lon = LON0 + (bx - ox) / (COSL * K);
            double lat = LAT1 - (by - (getHeight() - h) / 2) / K;
            return new Point2D.Double(lat, lon);
        }

        private static double tileX(double lon, int z) {
            return (lon + 180.0) / 360.0 * (1 << z);
        }

        private static double tileY(double lat, int z) {
            double clamped = Math.max(-85.05112878, Math.min(85.05112878, lat));
            double sin = Math.sin(Math.toRadians(clamped));
            return (0.5 - Math.log((1 + sin) / (1 - sin)) / (4 * Math.PI)) * (1 << z);
        }

        private static double tileLatitude(double y, int z) {
            double n = Math.PI - 2 * Math.PI * y / (1 << z);
            return Math.toDegrees(Math.atan(Math.sinh(n)));
        }

        private void requestTile(int z, int x, int y) {
            String key = z + "/" + x + "/" + y;
            if (TILE_CACHE.containsKey(key) || !TILE_LOADING.add(key))
                return;
            Long failedAt = TILE_FAILED.get(key);
            if (failedAt != null && System.currentTimeMillis() - failedAt < 120000) {
                TILE_LOADING.remove(key);
                return;
            }
            TILE_FAILED.remove(key);
            TILE_LOADER.execute(() -> {
                try {
                    URI uri = URI.create("https://tile.openstreetmap.org/" + key + ".png");
                    HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                            .header("User-Agent", "FloodAid/1.0 (desktop route map)").GET().build();
                    HttpResponse<byte[]> response = TILE_CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
                    if (response.statusCode() != 200)
                        throw new IOException("OpenStreetMap tile request returned HTTP " + response.statusCode());
                    java.awt.image.BufferedImage image = javax.imageio.ImageIO
                            .read(new java.io.ByteArrayInputStream(response.body()));
                    if (image == null)
                        throw new IOException("OpenStreetMap returned an unreadable map tile");
                    TILE_CACHE.put(key, image);
                    if (TILE_CACHE.size() > MAX_CACHED_TILES) {
                        java.util.Iterator<String> keys = TILE_CACHE.keySet().iterator();
                        if (keys.hasNext())
                            TILE_CACHE.remove(keys.next());
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    TILE_FAILED.put(key, System.currentTimeMillis());
                    tileLoadFailed = true;
                } catch (IOException ex) {
                    TILE_FAILED.put(key, System.currentTimeMillis());
                    tileLoadFailed = true;
                } finally {
                    TILE_LOADING.remove(key);
                    repaint();
                }
            });
        }

        private int drawOpenStreetMap(Graphics2D g) {
            int z = Math.max(5, Math.min(12, 6 + (int) Math.floor(Math.log(zoom) / Math.log(2))));
            int tiles = 1 << z;
            Point2D.Double a = geoAt(0, 0), b = geoAt(getWidth(), getHeight());
            double minLon = Math.max(-180, Math.min(a.y, b.y));
            double maxLon = Math.min(180, Math.max(a.y, b.y));
            double minLat = Math.max(-85.05112878, Math.min(a.x, b.x));
            double maxLat = Math.min(85.05112878, Math.max(a.x, b.x));
            int minX = Math.max(0, (int) Math.floor(tileX(minLon, z)) - 1);
            int maxX = Math.min(tiles - 1, (int) Math.floor(tileX(maxLon, z)) + 1);
            int minY = Math.max(0, (int) Math.floor(tileY(maxLat, z)) - 1);
            int maxY = Math.min(tiles - 1, (int) Math.floor(tileY(minLat, z)) + 1);
            if ((long) (maxX - minX + 1) * (maxY - minY + 1) > 100)
                return 0;

            int drawn = 0;
            for (int x = minX; x <= maxX; x++)
                for (int y = minY; y <= maxY; y++) {
                    String key = z + "/" + x + "/" + y;
                    java.awt.image.BufferedImage image = TILE_CACHE.get(key);
                    if (image == null) {
                        requestTile(z, x, y);
                        continue;
                    }
                    drawn++;
                    double lon0 = x / (double) tiles * 360.0 - 180.0;
                    double lon1 = (x + 1) / (double) tiles * 360.0 - 180.0;
                    for (int band = 0; band < 16; band++) {
                        double y0 = y + band / 16.0, y1 = y + (band + 1) / 16.0;
                        double lat0 = tileLatitude(y0, z), lat1 = tileLatitude(y1, z);
                        Point2D.Double top = p(lat0, lon0), bottom = p(lat1, lon1);
                        int sy0 = band * TILE_SIZE / 16, sy1 = (band + 1) * TILE_SIZE / 16;
                        g.drawImage(image, (int) Math.round(top.x), (int) Math.round(top.y),
                                (int) Math.round(bottom.x), (int) Math.round(bottom.y),
                                0, sy0, TILE_SIZE, sy1, null);
                    }
                }
            return drawn;
        }

        /**
         * Route as screen points: a smooth curve, or the real road path when available.
         */
        private ArrayList<Point2D.Double> pts(Asg s, int idx) {
            ArrayList<Point2D.Double> out = new ArrayList<>();
            GeoRoutes.Route r = s.r();
            if (roads && r.path != null && r.path.length > 1) {
                for (double[] q : r.path)
                    out.add(p(q[0], q[1]));
                return out;
            }
            Point2D.Double A = p(s.a[0], s.a[1]), B = p(s.b[0], s.b[1]);
            double dx = B.x - A.x, dy = B.y - A.y, len = Math.hypot(dx, dy);
            if (len < 1) {
                out.add(A);
                out.add(B);
                return out;
            }
            double off = 0.24 * len * (idx % 2 == 0 ? 1 : -1) * (1 + 0.15 * (idx / 2));
            double cx = (A.x + B.x) / 2 - dy / len * off, cy = (A.y + B.y) / 2 + dx / len * off;
            for (int i = 0; i <= 56; i++) {
                double u = i / 56.0, v = 1 - u;
                out.add(new Point2D.Double(v * v * A.x + 2 * u * v * cx + u * u * B.x,
                        v * v * A.y + 2 * u * v * cy + u * u * B.y));
            }
            return out;
        }

        private static double segDist(Point2D.Double q, Point2D.Double a, Point2D.Double b) {
            double dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy;
            double u = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((q.x - a.x) * dx + (q.y - a.y) * dy) / l2));
            return Math.hypot(q.x - (a.x + u * dx), q.y - (a.y + u * dy));
        }

        private int pick(Point pt) {
            for (int i = 0; i < legendRects.size(); i++)
                if (legendRects.get(i).contains(pt))
                    return i;
            for (int i = 0; i < pillRects.size(); i++)
                if (pillRects.get(i).contains(pt))
                    return i;
            Point2D.Double q = new Point2D.Double(pt.x, pt.y);
            for (int i = 0; i < lastPts.size(); i++) {
                ArrayList<Point2D.Double> l = lastPts.get(i);
                for (int j = 0; j + 1 < l.size(); j++)
                    if (segDist(q, l.get(j), l.get(j + 1)) < 8)
                        return i;
            }
            return -1;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            for (Place pl : LiveFeed.PLACES) {
                Point2D.Double c = p(pl.lat, pl.lon);
                if (Math.hypot(c.x - e.getX(), c.y - e.getY()) < 9)
                    return pl.name + " | population " + fmt(pl.population);
            }
            for (Object[] h : LiveFeed.HUBS) {
                Point2D.Double c = p((Double) h[1], (Double) h[2]);
                if (Math.hypot(c.x - e.getX(), c.y - e.getY()) < 9)
                    return h[0] + " (volunteer hub)";
            }
            return null;
        }

        private static void halo(Graphics2D g, String t, float x, float y, Color fg, Color hl) {
            g.setColor(hl);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    if (dx != 0 || dy != 0)
                        g.drawString(t, x + dx * 1.4f, y + dy * 1.4f);
            g.setColor(fg);
            g.drawString(t, x, y);
        }

        private static double[] cum(ArrayList<Point2D.Double> l) {
            double[] c = new double[l.size()];
            for (int i = 1; i < c.length; i++)
                c[i] = c[i - 1] + l.get(i).distance(l.get(i - 1));
            return c;
        }

        private static Point2D.Double at(ArrayList<Point2D.Double> l, double[] c, double f) {
            double target = c[c.length - 1] * f;
            for (int i = 1; i < c.length; i++)
                if (c[i] >= target) {
                    double seg = c[i] - c[i - 1], u = seg == 0 ? 0 : (target - c[i - 1]) / seg;
                    return new Point2D.Double(l.get(i - 1).x + (l.get(i).x - l.get(i - 1).x) * u,
                            l.get(i - 1).y + (l.get(i).y - l.get(i - 1).y) * u);
                }
            return l.get(l.size() - 1);
        }

        private java.awt.image.BufferedImage bg;
        private MapTheme bgTheme;
        private double bgZoom, bgPx, bgPy;

        /**
         * Draws the still part of the map (water, grid, land, places) into an image.
         */
        private void buildBackground(int W, int H, MapTheme th) {
            if (bg == null || bg.getWidth() != W || bg.getHeight() != H)
                bg = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_RGB);
            Graphics2D g0 = bg.createGraphics();
            Graphics2D g = GuiMain.aa(g0);
            g.setPaint(new GradientPaint(0, 0, th.water1, 0, H, th.water2));
            g.fillRect(0, 0, W, H);
            GuiMain.waves(g, 0, W, H, H - 70, 0.0, new Color[] { GuiMain.alpha(Color.WHITE, 16),
                    GuiMain.alpha(Color.WHITE, 20), GuiMain.alpha(Color.WHITE, 26) }, 0.8);

            // graticule
            g.setStroke(new BasicStroke(1f));
            g.setColor(GuiMain.alpha(th.darkPanel ? Color.WHITE : th.ink, 18));
            for (int lo = 88; lo <= 92; lo++) {
                Point2D.Double a = p(LAT0, lo), b = p(LAT1, lo);
                g.draw(new Line2D.Double(a.x, a.y, b.x, b.y));
            }
            for (int la = 21; la <= 26; la++) {
                Point2D.Double a = p(la, LON0), b = p(la, LON1);
                g.draw(new Line2D.Double(a.x, a.y, b.x, b.y));
            }

            // land
            Path2D land = new Path2D.Double();
            for (int i = 0; i < BD.length; i++) {
                Point2D.Double q = p(BD[i][1], BD[i][0]);
                if (i == 0)
                    land.moveTo(q.x, q.y);
                else
                    land.lineTo(q.x, q.y);
            }
            land.closePath();
            g.setColor(new Color(0, 0, 0, 46));
            g.translate(4, 7);
            g.fill(land);
            g.translate(-4, -7);
            g.setPaint(new GradientPaint(0, 0, th.land1, 0, H, th.land2));
            g.fill(land);
            g.setPaint(null);
            g.setColor(th.border);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(land);

            // districts + hubs
            Font small = new Font(GuiMain.FONT, Font.PLAIN, 10), hubF = new Font(GuiMain.FONT, Font.BOLD, 11);
            for (Place pl : LiveFeed.PLACES) {
                Point2D.Double c = p(pl.lat, pl.lon);
                g.setColor(GuiMain.alpha(th.mute, 190));
                g.fill(new Ellipse2D.Double(c.x - 3, c.y - 3, 6, 6));
                if (zoom >= 1.8) {
                    g.setFont(small);
                    halo(g, pl.name, (float) c.x + 6, (float) c.y + 4, th.mute, GuiMain.alpha(th.land1, 220));
                }
            }
            for (Object[] h : LiveFeed.HUBS) {
                Point2D.Double c = p((Double) h[1], (Double) h[2]);
                g.setColor(GuiMain.alpha(GuiMain.BLUE, 230));
                g.fill(new RoundRectangle2D.Double(c.x - 5, c.y - 5, 10, 10, 4, 4));
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(1.4f));
                g.draw(new RoundRectangle2D.Double(c.x - 5, c.y - 5, 10, 10, 4, 4));
                g.setFont(hubF);
                halo(g, (String) h[0], (float) c.x + 8, (float) c.y + 4, th.ink, GuiMain.alpha(th.land1, 230));
            }
            g.dispose();
            g0.dispose();
            bgTheme = th;
            bgZoom = zoom;
            bgPx = panX;
            bgPy = panY;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = GuiMain.aa(g0);
            int W = getWidth(), H = getHeight();
            if (W < 10 || H < 10) {
                g.dispose();
                return;
            }
            MapTheme th = THEME;
            if (bg == null || bg.getWidth() != W || bg.getHeight() != H || bgTheme != th || bgZoom != zoom
                    || bgPx != panX || bgPy != panY)
                buildBackground(W, H, th); // the still part of the map is drawn once and reused every frame
            g.drawImage(bg, 0, 0, null);
            int tilesDrawn = drawOpenStreetMap(g);
            Font hubF = new Font(GuiMain.FONT, Font.BOLD, 11);

            // routes
            pillRects.clear();
            if (geometryDirty)
                rebuildGeometry();
            Font pillF = new Font(GuiMain.FONT, Font.BOLD, 11);
            for (int pass = 0; pass < 2; pass++)
                for (int i = 0; i < data.size(); i++) {
                    if ((i == sel) != (pass == 1))
                        continue;
                    Asg s = data.get(i);
                    ArrayList<Point2D.Double> l = lastPts.get(i);
                    double[] c = routeLengths.get(i);
                    boolean on = i == sel, dim = sel >= 0 && !on;
                    Path2D path = routePaths.get(i);
                    int al = dim ? 90 : 255;
                    if (on) {
                        g.setStroke(new BasicStroke(12f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g.setColor(GuiMain.alpha(s.color, 44));
                        g.draw(path);
                    }
                    g.setStroke(new BasicStroke(on ? 4.4f : 3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f,
                            new float[] { 10f, 7f }, (float) (t * 26 % 17)));
                    g.setColor(GuiMain.alpha(s.color, al));
                    g.draw(path);
                    Point2D.Double A = l.get(0), B = l.get(l.size() - 1);
                    if (c[c.length - 1] > 2) {
                        for (int d = 0; d < 3; d++) {
                            Point2D.Double q = at(l, c, (t * 0.10 + d / 3.0 + i * 0.17) % 1.0);
                            g.setColor(GuiMain.alpha(Color.WHITE, dim ? 120 : 255));
                            g.fill(new Ellipse2D.Double(q.x - 3.5, q.y - 3.5, 7, 7));
                            g.setColor(GuiMain.alpha(s.color, al));
                            g.setStroke(new BasicStroke(1.6f));
                            g.draw(new Ellipse2D.Double(q.x - 3.5, q.y - 3.5, 7, 7));
                        }
                        // arrow head
                        Point2D.Double pr = l.get(Math.max(0, l.size() - 3));
                        double ang = Math.atan2(B.y - pr.y, B.x - pr.x);
                        Path2D ar = new Path2D.Double();
                        ar.moveTo(B.x + Math.cos(ang) * 4, B.y + Math.sin(ang) * 4);
                        ar.lineTo(B.x + Math.cos(ang + 2.6) * 13, B.y + Math.sin(ang + 2.6) * 13);
                        ar.lineTo(B.x + Math.cos(ang - 2.6) * 13, B.y + Math.sin(ang - 2.6) * 13);
                        ar.closePath();
                        g.setColor(GuiMain.alpha(s.color, al));
                        g.fill(ar);
                    }
                    // destination ripple + volunteer marker
                    double ph = (t * 0.5 + i * 0.3) % 1.0;
                    g.setColor(GuiMain.alpha(s.color, (int) ((1 - ph) * (dim ? 50 : 120))));
                    g.setStroke(new BasicStroke(2f));
                    g.draw(new Ellipse2D.Double(B.x - 6 - 18 * ph, B.y - 6 - 18 * ph, 12 + 36 * ph, 12 + 36 * ph));
                    g.setColor(Color.WHITE);
                    g.fill(new Ellipse2D.Double(B.x - 7, B.y - 7, 14, 14));
                    g.setColor(GuiMain.alpha(s.color, al));
                    g.fill(new Ellipse2D.Double(B.x - 4, B.y - 4, 8, 8));
                    g.setStroke(new BasicStroke(2f));
                    g.draw(new Ellipse2D.Double(B.x - 7, B.y - 7, 14, 14));
                    g.setColor(GuiMain.alpha(s.color, al));
                    g.fill(new Ellipse2D.Double(A.x - 12, A.y - 12, 24, 24));
                    g.setColor(Color.WHITE);
                    g.setStroke(new BasicStroke(2f));
                    g.draw(new Ellipse2D.Double(A.x - 12, A.y - 12, 24, 24));
                    g.setFont(new Font(GuiMain.FONT, Font.BOLD, 13));
                    String ini = s.vol.substring(0, 1).toUpperCase();
                    g.drawString(ini, (float) (A.x - g.getFontMetrics().stringWidth(ini) / 2.0), (float) A.y + 5);
                    g.setFont(hubF);
                    halo(g, s.to, (float) B.x + 10, (float) B.y - 8, th.ink, GuiMain.alpha(th.land1, 230));

                    // label pill on the line
                    GeoRoutes.Route r = s.r();
                    String txt = on ? s.vol + "  " + String.format(Locale.ROOT, "%.0f km", r.km) : s.vol;
                    double[] fr = { 0.5, 0.36, 0.64, 0.26, 0.74, 0.43, 0.57, 0.31 };
                    Point2D.Double m = at(l, c, fr[i % fr.length]);
                    g.setFont(pillF);
                    int tw = g.getFontMetrics().stringWidth(txt), pw = tw + 20;
                    Rectangle2D.Double rect = new Rectangle2D.Double(m.x - pw / 2.0, m.y - 24, pw, 22);
                    for (int tries = 1; tries <= 6; tries++) { // nudge the label away from other labels
                        boolean hit = false;
                        for (Rectangle2D.Double q : pillRects)
                            if (q.intersects(rect))
                                hit = true;
                        if (!hit)
                            break;
                        rect.y = m.y - 24 + (tries % 2 == 0 ? -1 : 1) * 25 * ((tries + 1) / 2);
                    }
                    pillRects.add(rect);
                    g.setColor(th.darkPanel ? new Color(20, 32, 45, dim ? 150 : 238)
                            : new Color(255, 255, 255, dim ? 150 : 242));
                    g.fill(new RoundRectangle2D.Double(rect.x, rect.y, rect.width, rect.height, 22, 22));
                    g.setColor(GuiMain.alpha(s.color, al));
                    g.setStroke(new BasicStroke(1.4f));
                    g.draw(new RoundRectangle2D.Double(rect.x, rect.y, rect.width, rect.height, 22, 22));
                    g.setColor(th.darkPanel ? Color.WHITE : new Color(0x16202C));
                    g.drawString(txt, (float) (rect.x + 10), (float) (rect.y + 15));
                }
            // keep pill rect order = data order for picking
            ArrayList<Rectangle2D.Double> ordered = new ArrayList<>();
            for (int i = 0; i < data.size(); i++)
                ordered.add(null);
            int pi = 0;
            for (int pass = 0; pass < 2; pass++)
                for (int i = 0; i < data.size(); i++)
                    if ((i == sel) == (pass == 1) && pi < pillRects.size())
                        ordered.set(i, pillRects.get(pi++));
            pillRects.clear();
            for (Rectangle2D.Double r0 : ordered)
                pillRects.add(r0 == null ? new Rectangle2D.Double() : r0);

            drawLegend(g, th);
            // status line
            g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 11));
            g.setColor(th.darkPanel ? GuiMain.alpha(Color.WHITE, 230) : th.mute);
            g.drawString(status + "   |   wheel or + / - = zoom, drag = move, double-click = zoom in", 14, H - 12);
            String mapSource = tilesDrawn > 0 ? "© OpenStreetMap contributors"
                    : tileLoadFailed ? "OpenStreetMap unavailable · showing fallback map" : "Loading OpenStreetMap...";
            Font sourceFont = new Font(GuiMain.FONT, Font.PLAIN, 10);
            g.setFont(sourceFont);
            int sourceWidth = g.getFontMetrics().stringWidth(mapSource);
            int sourceX = W - sourceWidth - 22;
            g.setColor(new Color(255, 255, 255, 225));
            g.fillRoundRect(sourceX - 5, H - 27, sourceWidth + 12, 19, 8, 8);
            g.setColor(new Color(0x465564));
            g.drawString(mapSource, sourceX, H - 13);
            g.dispose();
        }

        private void rebuildGeometry() {
            lastPts.clear();
            routeLengths.clear();
            routePaths.clear();
            for (int i = 0; i < data.size(); i++) {
                ArrayList<Point2D.Double> points = pts(data.get(i), i);
                Path2D path = new Path2D.Double();
                for (int j = 0; j < points.size(); j++) {
                    Point2D.Double point = points.get(j);
                    if (j == 0)
                        path.moveTo(point.x, point.y);
                    else
                        path.lineTo(point.x, point.y);
                }
                lastPts.add(points);
                routeLengths.add(cum(points));
                routePaths.add(path);
            }
            geometryDirty = false;
        }

        private void drawLegend(Graphics2D g, MapTheme th) {
            legendRects.clear();
            int rowH = 26, w = 372, x = 14, y = 14;
            int rows = Math.max(1, data.size());
            int h = 34 + rows * rowH;
            Color bg = th.darkPanel ? new Color(14, 24, 36, 226) : new Color(255, 255, 255, 236);
            Color fg = th.darkPanel ? Color.WHITE : new Color(0x16202C),
                    mu = th.darkPanel ? new Color(0xA9BDCD) : new Color(0x6B7A8C);
            g.setColor(bg);
            g.fill(new RoundRectangle2D.Double(x, y, w, h, 18, 18));
            g.setColor(GuiMain.alpha(th.darkPanel ? Color.WHITE : GuiMain.ACCENT, 50));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new RoundRectangle2D.Double(x, y, w, h, 18, 18));
            g.setFont(new Font(GuiMain.FONT, Font.BOLD, 12));
            g.setColor(mu);
            g.drawString("VOLUNTEER ROUTES", x + 14, y + 21);
            if (data.isEmpty()) {
                g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 12));
                g.setColor(fg);
                g.drawString("No volunteer assigned yet. Press \"Assign volunteers\".", x + 14, y + 34 + 17);
                return;
            }
            for (int i = 0; i < data.size(); i++) {
                Asg s = data.get(i);
                int ry = y + 30 + i * rowH;
                Rectangle2D.Double rr = new Rectangle2D.Double(x + 6, ry, w - 12, rowH - 2);
                legendRects.add(rr);
                if (i == sel) {
                    g.setColor(GuiMain.alpha(s.color, 40));
                    g.fill(new RoundRectangle2D.Double(rr.x, rr.y, rr.width, rr.height, 12, 12));
                }
                g.setColor(s.color);
                g.fill(new Ellipse2D.Double(x + 14, ry + 7, 10, 10));
                g.setFont(new Font(GuiMain.FONT, Font.BOLD, 12));
                g.setColor(fg);
                g.drawString(s.vol, x + 32, ry + 16);
                g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 12));
                g.setColor(mu);
                GeoRoutes.Route r = s.r();
                String txt = s.from + " \u2192 " + s.to;
                g.drawString(GuiMain.fit(txt, g, 170), x + 92, ry + 16);
                String km = String.format(Locale.ROOT, "%.0f km", r.km) + "  " + GeoRoutes.time(r.minutes);
                g.setColor(fg);
                g.setFont(new Font(GuiMain.FONT, Font.BOLD, 11));
                g.drawString(km, x + w - 12 - g.getFontMetrics().stringWidth(km), ry + 16);
            }
            Asg s = selected();
            if (s != null) { // detail card for the selected route
                GeoRoutes.Route r = s.r();
                int cw = 318, ch = 112, cx = getWidth() - cw - 14, cy = getHeight() - ch - 34;
                g.setColor(bg);
                g.fill(new RoundRectangle2D.Double(cx, cy, cw, ch, 18, 18));
                g.setColor(s.color);
                g.fill(new RoundRectangle2D.Double(cx, cy + 14, 5, ch - 28, 5, 5));
                g.setFont(new Font(GuiMain.FONT, Font.BOLD, 15));
                g.setColor(fg);
                g.drawString(s.vol + "  (" + s.skill + ")", cx + 18, cy + 26);
                g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 13));
                g.setColor(mu);
                g.drawString(GuiMain.fit(s.from + " \u2192 " + s.to, g, cw - 30), cx + 18, cy + 47);
                g.setFont(new Font(GuiMain.FONT, Font.BOLD, 20));
                g.setColor(s.color);
                g.drawString(String.format(Locale.ROOT, "%.0f km", r.km) + "  \u00B7  " + GeoRoutes.time(r.minutes),
                        cx + 18, cy + 75);
                g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 11));
                g.setColor(mu);
                g.drawString("Source: " + r.source, cx + 18, cy + 97);
            }
        }
    }

    /**
     * "Route Map" page: map + route style switch + route planner. You only type the
     * places (From, To):
     * the road distance and travel time are found automatically (OSRM /
     * OpenStreetMap).
     */
    static class RouteMapPage extends JPanel {
        static final Color[] COLORS = { new Color(0x0F8B8D), new Color(0xEE6C4D), new Color(0x7C5CBF),
                new Color(0x2FA36B), new Color(0x3B82C4), new Color(0xD64545), new Color(0xEE9A34),
                new Color(0xE056A0) };
        private final ReliefNetworkSystem sys;
        private final java.util.function.BiConsumer<String, Color> say;
        private final Runnable afterChange;
        private final MapCanvas canvas = new MapCanvas();
        private final ArrayList<Asg> planned = new ArrayList<>(); // routes typed in the planner
        private final java.util.HashSet<String> inflight = new java.util.HashSet<>(),
                geoBusy = new java.util.HashSet<>(),
                geoFailed = new java.util.HashSet<>();
        private boolean gotNew = false; // true when at least one real road route finished downloading

        RouteMapPage(ReliefNetworkSystem sys, java.util.function.BiConsumer<String, Color> say, Runnable afterChange) {
            super(new BorderLayout());
            this.sys = sys;
            this.say = say;
            this.afterChange = afterChange;
            setOpaque(false);

            GuiMain.Combo<String> styleBox = new GuiMain.Combo<>(new String[] { "Curved line", "Real road path" });
            styleBox.addActionListener(e -> {
                canvas.roads = styleBox.getSelectedIndex() == 1;
                canvas.geometryDirty = true;
                canvas.repaint();
            });

            // ---- route planner: type places only, distance is automatic ----
            GuiMain.Input volF = new GuiMain.Input(9, "Volunteer"), fromF = new GuiMain.Input(11, "From (base)"),
                    toF = new GuiMain.Input(11, "To (area)");
            GuiMain.Btn find = new GuiMain.Btn("Find route + distance", GuiMain.ACCENT);
            GuiMain.Btn assign = new GuiMain.Btn("Assign volunteers", GuiMain.PURPLE, true);
            GuiMain.Btn gmaps = new GuiMain.Btn("Open in Google Maps", GuiMain.BLUE);
            GuiMain.Btn refresh = new GuiMain.Btn("Refresh distances", GuiMain.PURPLE, true);
            GuiMain.Btn clear = new GuiMain.Btn("Clear my routes", GuiMain.RED, true);
            GuiMain.Btn zoomIn = new GuiMain.Btn("Zoom +", GuiMain.BLUE, true);
            GuiMain.Btn zoomOut = new GuiMain.Btn("Zoom -", GuiMain.BLUE, true);
            GuiMain.Btn reset = new GuiMain.Btn("Reset view", GuiMain.MUTED, true);
            for (GuiMain.Btn b : new GuiMain.Btn[] { find, assign, gmaps, refresh, clear, zoomIn, zoomOut, reset })
                b.setBorder(new EmptyBorder(8, 14, 8, 14));

            find.addActionListener(e -> {
                String vn = volF.getText().trim(), from = fromF.getText().trim(), to = toF.getText().trim();
                Volunteer known = vn.isEmpty() ? null : sys.findVolunteer(vn);
                if (from.isEmpty() && known != null)
                    from = known.getLocation(); // volunteer's base is used when From is empty
                if (from.isEmpty() || to.isEmpty()) {
                    say.accept("Type a From place and a To place", GuiMain.ORANGE);
                    return;
                }
                final String fv = vn.isEmpty() ? "Route " + (planned.size() + 1) : vn, ff = from, ft = to;
                say.accept("Finding " + ff + " to " + ft + " ...", GuiMain.BLUE);
                new SwingWorker<Object[], Void>() {
                    @Override
                    protected Object[] doInBackground() {
                        double[] a = GeoRoutes.locate(ff), b = GeoRoutes.locate(ft);
                        if (a == null || b == null)
                            return new Object[] { null, a == null ? ff : ft };
                        return new Object[] { a, b, GeoRoutes.fetch(a, b) };
                    }

                    @Override
                    protected void done() {
                        try {
                            Object[] r = get();
                            if (r[0] == null) {
                                say.accept("Could not find the place \"" + r[1]
                                        + "\". Check the spelling or connect to the internet", GuiMain.RED);
                                return;
                            }
                            Asg s = new Asg();
                            s.vol = fv;
                            s.skill = known == null ? "planned route" : known.getSkill();
                            s.from = ff;
                            s.to = ft;
                            s.a = (double[]) r[0];
                            s.b = (double[]) r[1];
                            s.route = (GeoRoutes.Route) r[2];
                            planned.add(s);
                            refresh();
                            canvas.select(fv);
                            say.accept(String.format(Locale.ROOT, "%s: %s to %s = %.0f km, %s (%s)", fv, ff, ft,
                                    s.route.km, GeoRoutes.time(s.route.minutes), s.route.source), GuiMain.GREEN);
                        } catch (Exception ex) {
                            say.accept("Could not calculate the route", GuiMain.RED);
                        }
                    }
                }.execute();
            });
            assign.addActionListener(e -> {
                sys.assignVolunteers();
                afterChange.run();
                say.accept("Volunteers assigned. Distances are calculated automatically", GuiMain.GREEN);
            });
            gmaps.addActionListener(e -> {
                Asg s = canvas.selected() != null ? canvas.selected() : canvas.first();
                if (s == null) {
                    say.accept("Assign volunteers or find a route first", GuiMain.ORANGE);
                    return;
                }
                try {
                    GeoRoutes.openGoogleMaps(s.a, s.b);
                    say.accept("Opened " + s.from + " to " + s.to + " in Google Maps", GuiMain.GREEN);
                } catch (Exception ex) {
                    say.accept("Could not open the browser: " + ex.getMessage(), GuiMain.RED);
                }
            });
            refresh.addActionListener(e -> {
                GeoRoutes.clearCache();
                geoFailed.clear();
                refresh();
                say.accept("Downloading road distances again...", GuiMain.BLUE);
            });
            clear.addActionListener(e -> {
                planned.clear();
                refresh();
                say.accept("Your typed routes were cleared", GuiMain.ORANGE);
            });
            zoomIn.addActionListener(e -> canvas.zoomAt(1.6, canvas.getWidth() / 2.0, canvas.getHeight() / 2.0));
            zoomOut.addActionListener(e -> canvas.zoomAt(1 / 1.6, canvas.getWidth() / 2.0, canvas.getHeight() / 2.0));
            reset.addActionListener(e -> canvas.resetView());

            JPanel r1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
            r1.setOpaque(false);
            r1.add(GuiMain.label("Route style"));
            r1.add(styleBox);
            r1.add(zoomIn);
            r1.add(zoomOut);
            r1.add(reset);
            JPanel r2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
            r2.setOpaque(false);
            r2.add(GuiMain.label("Route"));
            r2.add(volF);
            r2.add(fromF);
            r2.add(toF);
            r2.add(find);
            JPanel r3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
            r3.setOpaque(false);
            r3.add(assign);
            r3.add(gmaps);
            r3.add(refresh);
            r3.add(clear);
            JPanel bar = new JPanel(new GridLayout(3, 1, 0, 2));
            bar.setOpaque(false);
            bar.add(r1);
            bar.add(r2);
            bar.add(r3);

            GuiMain.Card card = new GuiMain.Card(new BorderLayout(0, 8));
            card.add(bar, BorderLayout.NORTH);
            card.add(canvas, BorderLayout.CENTER);
            add(card, BorderLayout.CENTER);
        }

        /** Looks up a place name in the background (OpenStreetMap), then redraws. */
        private void geocodeLater(String name) {
            String k = name == null ? "" : name.trim().toLowerCase();
            if (k.isEmpty() || k.equals("-") || geoFailed.contains(k)
                    || System.currentTimeMillis() - GeoRoutes.lastFail < 120000 || !geoBusy.add(k))
                return;
            new SwingWorker<double[], Void>() {
                @Override
                protected double[] doInBackground() {
                    return GeoRoutes.locate(name);
                }

                @Override
                protected void done() {
                    geoBusy.remove(k);
                    try {
                        if (get() == null)
                            geoFailed.add(k);
                        else
                            afterChange.run();
                    } catch (Exception ex) {
                        geoFailed.add(k);
                    }
                }
            }.execute();
        }

        /**
         * Rebuilds the map from the volunteer assignments + typed routes and downloads
         * real distances in the background.
         */
        void refresh() {
            ArrayList<Asg> list = new ArrayList<>();
            int i = 0;
            for (Volunteer v : sys.getVolunteers()) {
                if (v.isAvailable())
                    continue;
                double[] a = GeoRoutes.coordCached(v.getLocation()), b = GeoRoutes.coordCached(v.getAssignedArea());
                if (a == null)
                    geocodeLater(v.getLocation());
                if (b == null)
                    geocodeLater(v.getAssignedArea());
                if (a == null || b == null)
                    continue;
                Asg s = new Asg();
                s.vol = v.getName();
                s.skill = v.getSkill();
                s.from = v.getLocation();
                s.to = v.getAssignedArea();
                s.a = a;
                s.b = b;
                s.route = GeoRoutes.cached(a, b);
                if (s.route == null && GeoRoutes.air(a, b) < 0.5)
                    s.route = GeoRoutes.estimate(a, b); // same place: nothing to download (stops the endless refresh
                                                        // loop)
                s.color = COLORS[i++ % COLORS.length];
                list.add(s);
            }
            for (Asg s : planned) {
                s.color = COLORS[i++ % COLORS.length];
                list.add(s);
            }
            canvas.setData(list);
            updateStatus(list);
            boolean offline = System.currentTimeMillis() - GeoRoutes.lastFail < 120000;
            for (Asg s : list) {
                if (s.route != null || offline || !inflight.add(GeoRoutes.key(s.a, s.b)))
                    continue;
                final Asg fs = s;
                new SwingWorker<GeoRoutes.Route, Void>() {
                    @Override
                    protected GeoRoutes.Route doInBackground() {
                        return GeoRoutes.fetch(fs.a, fs.b);
                    }

                    @Override
                    protected void done() {
                        inflight.remove(GeoRoutes.key(fs.a, fs.b));
                        try {
                            GeoRoutes.Route r = get();
                            if (!r.source.startsWith("Estimate")) {
                                fs.route = r;
                                gotNew = true;
                                canvas.geometryDirty = true;
                            }
                        } catch (Exception ignored) {
                        }
                        canvas.repaint();
                        if (inflight.isEmpty() && gotNew) { // refresh only once, when the last download has finished
                            gotNew = false;
                            say.accept("Road distances loaded automatically (OSRM road network)", GuiMain.GREEN);
                            afterChange.run(); // updates the distance column on the Volunteers page
                        }
                    }
                }.execute();
            }
        }

        private void updateStatus(ArrayList<Asg> list) {
            int real = 0;
            String src = "";
            for (Asg s : list)
                if (s.route != null && !s.route.source.startsWith("Estimate")) {
                    real++;
                    src = s.route.source;
                }
            canvas.status = list.isEmpty() ? "Distances: -"
                    : real == list.size()
                            ? "Distances: " + src
                            : real == 0 ? "Distances: calculating real roads..." : "Distances: loading real roads...";
        }
    }

    // =====================================================================================
    // APP FLOW: animated welcome splash -> login -> Admin dashboard OR Family
    // portal (sign for relief)
    // =====================================================================================

    /** Admin login. Change these two values to your own. */
    static final String ADMIN_USER = "admin", ADMIN_PASS = "admin123";

    static double clamp01(double x) {
        return Math.max(0, Math.min(1, x));
    }

    static double easeOut(double x) {
        return 1 - Math.pow(1 - x, 3);
    }

    static double easeOutBack(double x) {
        double c1 = 1.70158, c3 = c1 + 1;
        return 1 + c3 * Math.pow(x - 1, 3) + c1 * Math.pow(x - 1, 2);
    }

    static Color ca(Color c, double a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.max(0, Math.min(255, 255 * a)));
    }

    /** Layered animated sine waves filling the area below baseY. */
    static void paintWaves(Graphics2D g, int w, int h, double t, double baseY, double amp, Color... cols) {
        for (int k = 0; k < cols.length; k++) {
            Path2D p = new Path2D.Double();
            p.moveTo(0, h);
            for (int x = 0; x <= w + 6; x += 6) {
                double y = baseY + k * 16
                        + Math.sin(x / (80.0 + k * 25) + t * (1.1 + k * 0.4) + k * 1.9) * amp * (1 + k * 0.3);
                p.lineTo(x, y);
            }
            p.lineTo(w + 6, h);
            p.closePath();
            g.setColor(cols[k]);
            g.fill(p);
        }
    }

    /** Rising translucent bubbles. */
    static void paintBubbles(Graphics2D g, int w, int h, double t, int count, long seed) {
        java.util.Random rnd = new java.util.Random(seed);
        for (int i = 0; i < count; i++) {
            double bx = rnd.nextDouble() * w, size = 4 + rnd.nextDouble() * 14, speed = 0.04 + rnd.nextDouble() * 0.08,
                    phase = rnd.nextDouble();
            double prog = (t * speed + phase) % 1.0;
            double y = h * (1 - prog), x = bx + Math.sin(t * 1.2 + i) * 12;
            int a = (int) (80 * Math.sin(Math.PI * prog));
            g.setColor(new Color(255, 255, 255, Math.max(0, a / 3)));
            g.fill(new Ellipse2D.Double(x, y, size, size));
            g.setColor(new Color(255, 255, 255, Math.max(0, a)));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new Ellipse2D.Double(x, y, size, size));
        }
    }

    // ---------------------------------------------------------------------------------
    // Login (Admin / Family sign in / Family create account)
    // ---------------------------------------------------------------------------------

    /** Password box with a show / hide (eye) button on the right. */
    static class PassInput extends JPasswordField {
        private boolean focused, shown, overEye;
        private static final int EYE = 44;

        PassInput(int cols) {
            super(cols);
            setFont(GuiMain.BASE);
            setForeground(GuiMain.TEXT);
            setCaretColor(GuiMain.ACCENT);
            setOpaque(false);
            setEchoChar('\u2022');
            setBorder(new EmptyBorder(9, 13, 9, EYE));
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    focused = true;
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    focused = false;
                    repaint();
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getX() > getWidth() - EYE)
                        toggle();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    overEye = false;
                    repaint();
                }
            });
            addMouseMotionListener(new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    boolean o = e.getX() > getWidth() - EYE;
                    if (o != overEye) {
                        overEye = o;
                        repaint();
                    }
                    setCursor(Cursor.getPredefinedCursor(o ? Cursor.HAND_CURSOR : Cursor.TEXT_CURSOR));
                }
            });
            setToolTipText("Click the eye to show or hide the password");
        }

        void toggle() {
            shown = !shown;
            setEchoChar(shown ? (char) 0 : '\u2022');
            repaint();
        }

        /** Clears the text and hides the password again. */
        void reset() {
            shown = false;
            setEchoChar('\u2022');
            setText("");
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = GuiMain.aa(g);
            g2.setColor(Color.WHITE);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            if (focused) {
                g2.setColor(GuiMain.alpha(GuiMain.ACCENT, 50));
                g2.setStroke(new BasicStroke(3f));
                g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 12, 12);
            }
            g2.setColor(focused ? GuiMain.ACCENT : new Color(0xCFD7E1));
            g2.setStroke(new BasicStroke(1.2f));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            g2.dispose();
            super.paintComponent(g);

            // eye icon (crossed out while the password is hidden)
            Graphics2D e = GuiMain.aa(g);
            double cx = getWidth() - EYE / 2.0 - 1, cy = getHeight() / 2.0;
            if (overEye) {
                e.setColor(GuiMain.alpha(GuiMain.ACCENT, 22));
                e.fill(new Ellipse2D.Double(cx - 15, cy - 15, 30, 30));
            }
            e.setColor(shown ? GuiMain.ACCENT : GuiMain.MUTED);
            e.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D eye = new Path2D.Double();
            eye.moveTo(cx - 9, cy);
            eye.quadTo(cx, cy - 10, cx + 9, cy);
            eye.quadTo(cx, cy + 10, cx - 9, cy);
            e.draw(eye);
            e.fill(new Ellipse2D.Double(cx - 3, cy - 3, 6, 6));
            if (!shown)
                e.draw(new Line2D.Double(cx - 8, cy + 8, cx + 8, cy - 8));
            e.dispose();
        }
    }

    /**
     * Sliding two-option switch (glass style so it looks good on the coloured login
     * background).
     */
    static class RoleToggle extends JComponent {
        private final String[] names;
        private int sel;
        private double pos;
        private final javax.swing.Timer tick;

        RoleToggle(String[] names, java.util.function.IntConsumer onChange) {
            this.names = names;
            setPreferredSize(new Dimension(360, 46));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tick = new javax.swing.Timer(16, e -> {
                pos += (sel - pos) * 0.25;
                if (Math.abs(sel - pos) < 0.01) {
                    pos = sel;
                    ((javax.swing.Timer) e.getSource()).stop();
                }
                repaint();
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    int i = Math.max(0, Math.min(names.length - 1, e.getX() * names.length / Math.max(1, getWidth())));
                    if (i != sel) {
                        sel = i;
                        tick.restart();
                        onChange.accept(i);
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = GuiMain.aa(g);
            int w = getWidth(), h = getHeight(), n = names.length, sw = w / n;
            g2.setColor(new Color(255, 255, 255, 150));
            g2.fillRoundRect(0, 0, w, h, h, h);
            g2.setColor(new Color(255, 255, 255, 220));
            g2.setStroke(new BasicStroke(1.2f));
            g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);
            g2.setPaint(
                    new GradientPaint((float) (pos * sw), 0, GuiMain.ACCENT, (float) (pos * sw + sw), 0, GuiMain.BLUE));
            g2.fillRoundRect((int) (pos * sw) + 3, 3, sw - 6, h - 6, h, h);
            g2.setPaint(null);
            g2.setFont(GuiMain.BOLD);
            for (int i = 0; i < n; i++) {
                double near = 1 - Math.min(1, Math.abs(pos - i));
                g2.setColor(near > 0.5 ? Color.WHITE : new Color(0x4F6479));
                g2.drawString(names[i], i * sw + (sw - g2.getFontMetrics().stringWidth(names[i])) / 2, h / 2 + 5);
            }
            g2.dispose();
        }
    }

    /**
     * Left side of the login window: animated gradient, rain, ripples, waves,
     * bubbles and a welcome message.
     */
    static class HeroPanel extends JPanel {
        double t;
        private static final String[] FEATURES = { "Priority-based relief allocation", "Live rainfall and river data",
                "Nearest volunteer routing", "Signed, duplicate-free relief" };

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = GuiMain.aa(g0);
            int w = getWidth(), h = getHeight();
            g.setPaint(new LinearGradientPaint(0, 0, w, h, new float[] { 0f, 0.6f, 1f },
                    new Color[] { new Color(0x07182A), new Color(0x0C3A52), new Color(0x0F8B8D) }));
            g.fillRect(0, 0, w, h);
            g.setPaint(new RadialGradientPaint(w * 0.75f, h * 0.2f, 280f, new float[] { 0f, 1f },
                    new Color[] { new Color(111, 227, 216, 60), new Color(111, 227, 216, 0) }));
            g.fillRect(0, 0, w, h);
            GuiMain.orb(g, w * 0.30 + 34 * Math.sin(t * 0.6), h * 0.50 + 20 * Math.cos(t * 0.5), 240,
                    new Color(0x7C5CBF), 40);
            paintBubbles(g, w, h, t, 22, 5);

            // gentle diagonal rain
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < 28; i++) {
                double sp = 0.16 + (i % 5) * 0.05, prog = (t * sp + i * 0.137) % 1.0;
                double rx = ((i * 53) % Math.max(1, w)) - prog * 40, ry = prog * (h + 80) - 40;
                g.setColor(new Color(255, 255, 255, (int) (46 * Math.sin(Math.PI * prog))));
                g.draw(new Line2D.Double(rx, ry, rx - 4, ry + 15));
            }

            paintWaves(g, w, h, t, h - 120, 9, new Color(15, 139, 141, 85), new Color(59, 130, 196, 70),
                    new Color(255, 255, 255, 34));

            // ripple rings behind the logo
            g.setStroke(new BasicStroke(1.6f));
            for (int k = 0; k < 3; k++) {
                double ph = (t * 0.3 + k / 3.0) % 1.0, rad = 26 + ph * 64;
                g.setColor(new Color(111, 227, 216, (int) ((1 - ph) * 95)));
                g.draw(new Ellipse2D.Double(71 - rad, 67 - rad, 2 * rad, 2 * rad));
            }
            g.setPaint(new GradientPaint(48, 44, new Color(0x19B5B7), 94, 90, new Color(0x0B6E80)));
            g.fillRoundRect(48, 44, 46, 46, 14, 14);
            g.setPaint(null);
            GuiMain.icon(g, 7, 71, 67, 26, Color.WHITE);
            g.setColor(Color.WHITE);
            g.setFont(new Font(GuiMain.FONT, Font.BOLD, 17));
            g.drawString("Flood Victim Rescue", 106, 62);
            g.drawString("and Relief Network", 106, 84);

            double a1 = clamp01((t - 0.2) / 0.6), a2 = clamp01((t - 0.5) / 0.6);
            g.setFont(new Font(GuiMain.FONT, Font.BOLD, 48));
            g.setColor(ca(Color.WHITE, a1));
            g.drawString("Welcome", 48, (int) (192 + (1 - easeOut(a1)) * 22));
            g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 21));
            g.setColor(ca(new Color(156, 224, 225), a2));
            g.drawString("to the flood relief command centre", 50, (int) (228 + (1 - easeOut(a2)) * 16));

            for (int i = 0; i < FEATURES.length; i++) {
                double a = clamp01((t - 1.1 - i * 0.35) / 0.5);
                if (a <= 0)
                    continue;
                int y = 304 + i * 46, x = 50 + (int) ((1 - easeOut(a)) * 30);
                g.setColor(ca(new Color(111, 227, 216), 0.25 * a));
                g.fillOval(x, y - 18, 28, 28);
                g.setColor(ca(new Color(111, 227, 216), a));
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(x + 8, y - 4, x + 12, y);
                g.drawLine(x + 12, y, x + 20, y - 10);
                g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 16));
                g.setColor(ca(new Color(235, 245, 250), a));
                g.drawString(FEATURES[i], x + 42, y + 1);
            }
            g.dispose();
        }
    }

    /**
     * Login window. Three modes: 0 = Admin sign in, 1 = Family sign in, 2 = Family
     * create account (own password).
     * Every password box has an eye button to show / hide the password.
     */
    static class LoginFrame extends JFrame {
        private final ReliefNetworkSystem sys;
        private int mode = 0;
        private final HeroPanel hero = new HeroPanel();
        private final GuiMain.Input userF = new GuiMain.Input(18, "");
        private final GuiMain.Input famF = new GuiMain.Input(4, "");
        private final PassInput passF = new PassInput(18), confirmF = new PassInput(18);
        private final GuiMain.Combo<String> areaBox = new GuiMain.Combo<>();
        private final JLabel error = new JLabel(" "), hint = new JLabel(" "), switchLink = new JLabel(" ");
        private final GuiMain.Btn signBtn = new GuiMain.Btn("Sign in", GuiMain.ACCENT);
        private final RoleToggle toggle = new RoleToggle(new String[] { "Admin", "Family" },
                i -> setMode(i == 0 ? 0 : 1));
        private final JPanel form = new JPanel() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = GuiMain.aa(g0);
                int w = getWidth(), h = getHeight();
                double t = hero.t;
                g.setPaint(new GradientPaint(0, 0, new Color(0xD9F2F4), w, h, new Color(0xE8E1FA)));
                g.fillRect(0, 0, w, h);
                GuiMain.orb(g, w * (0.88 + 0.04 * Math.sin(t * 0.8)), h * 0.08, 280, new Color(0x19D3C5), 80);
                GuiMain.orb(g, w * 0.08, h * (0.92 + 0.03 * Math.cos(t * 0.6)), 320, new Color(0xFF8FC7), 70);
                GuiMain.orb(g, w * 0.62, h * (0.52 + 0.04 * Math.sin(t * 0.5)), 230, new Color(0xFFC857), 38);
                g.dispose();
            }
        };
        private final javax.swing.Timer anim;

        LoginFrame(ReliefNetworkSystem sys) {
            super(APP_NAME + " | Sign in");
            this.sys = sys;
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            setSize(1040, 740);
            setResizable(false);
            setLocationRelativeTo(null);
            for (Area a : sys.getAreas())
                areaBox.addItem(a.getName());

            JPanel root = new JPanel(new BorderLayout());
            root.setBackground(new Color(0xD9F2F4));
            hero.setPreferredSize(new Dimension(520, 0));
            root.add(hero, BorderLayout.WEST);

            form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
            form.setOpaque(true);
            form.setBorder(new EmptyBorder(36, 60, 28, 60));
            root.add(form, BorderLayout.CENTER);
            setContentPane(root);

            error.setFont(GuiMain.SMALL_BOLD);
            error.setForeground(GuiMain.RED);
            hint.setFont(GuiMain.SMALL);
            hint.setForeground(new Color(0x4F6479));
            switchLink.setFont(GuiMain.BOLD);
            switchLink.setForeground(GuiMain.ACCENT);
            switchLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            switchLink.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    setMode(mode == 1 ? 2 : 1);
                }
            });
            signBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
            signBtn.addActionListener(e -> signIn());
            getRootPane().setDefaultButton(signBtn);

            setMode(0);
            anim = new javax.swing.Timer(33, e -> {
                hero.t += 0.033;
                hero.repaint();
                form.repaint();
            });
            anim.start();
        }

        @Override
        public void dispose() {
            if (anim != null)
                anim.stop();
            super.dispose();
        }

        /** A label above a field, stacked and left-aligned. */
        private JPanel fieldBox(String text, JComponent c) {
            JPanel p = new JPanel();
            p.setOpaque(false);
            p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
            JLabel l = GuiMain.label(text);
            l.setAlignmentX(0);
            l.setForeground(new Color(0x4F6479));
            c.setAlignmentX(0);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
            p.add(l);
            p.add(Box.createVerticalStrut(6));
            p.add(c);
            p.setAlignmentX(0);
            p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 72));
            return p;
        }

        /** Two boxes side by side. */
        private JPanel two(JComponent a, JComponent b) {
            JPanel p = new JPanel(new GridLayout(1, 2, 14, 0));
            p.setOpaque(false);
            p.add(a);
            p.add(b);
            p.setAlignmentX(0);
            p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 72));
            return p;
        }

        private void setMode(int m) {
            mode = m;
            userF.setText("");
            famF.setText("4");
            passF.reset();
            confirmF.reset();
            error.setText(" ");
            rebuild();
            userF.requestFocusInWindow();
        }

        private void rebuild() {
            form.removeAll();
            JLabel title = new JLabel(mode == 2 ? "Create your account" : "Welcome back");
            title.setFont(new Font(GuiMain.FONT, Font.BOLD, 30));
            title.setForeground(new Color(0x10253B));
            title.setAlignmentX(0);
            JLabel sub = new JLabel(mode == 0 ? "Sign in to manage the relief operation"
                    : mode == 1 ? "Sign in to see and sign for your relief"
                            : "Choose your own password to open your family portal");
            sub.setFont(GuiMain.BASE);
            sub.setForeground(new Color(0x4F6479));
            sub.setAlignmentX(0);
            toggle.setAlignmentX(0);
            toggle.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
            error.setAlignmentX(0);
            switchLink.setAlignmentX(0);
            hint.setAlignmentX(0);

            form.add(title);
            form.add(Box.createVerticalStrut(6));
            form.add(sub);
            form.add(Box.createVerticalStrut(22));
            form.add(toggle);
            form.add(Box.createVerticalStrut(22));
            if (mode == 0) {
                form.add(fieldBox("Username", userF));
                form.add(Box.createVerticalStrut(16));
                form.add(fieldBox("Password", passF));
            } else if (mode == 1) {
                form.add(fieldBox("Full name", userF));
                form.add(Box.createVerticalStrut(16));
                form.add(fieldBox("Password", passF));
            } else {
                form.add(fieldBox("Full name", userF));
                form.add(Box.createVerticalStrut(12));
                form.add(two(fieldBox("Area", areaBox), fieldBox("Family members", famF)));
                form.add(Box.createVerticalStrut(12));
                form.add(fieldBox("Password", passF));
                form.add(Box.createVerticalStrut(12));
                form.add(fieldBox("Confirm password", confirmF));
            }
            form.add(Box.createVerticalStrut(10));
            form.add(error);
            form.add(Box.createVerticalStrut(10));
            form.add(signBtn);
            form.add(Box.createVerticalStrut(14));
            signBtn.setText(mode == 2 ? "Create account" : "Sign in");
            if (mode != 0) {
                switchLink.setText(mode == 1 ? "New family? Create an account" : "Already have an account? Sign in");
                form.add(switchLink);
                form.add(Box.createVerticalStrut(12));
            }
            hint.setText(mode == 0
                    ? "<html><body style='width:330px'>Demo admin login: <b>admin</b> / <b>admin123</b>. Click the eye icon to show or hide the password.</body></html>"
                    : mode == 1
                            ? "<html><body style='width:330px'>Use your full name and the password you chose when you created your account. Click the eye icon to show or hide it.</body></html>"
                            : "<html><body style='width:330px'>Choose any password you like (at least 4 characters). If the relief admin already added you, use the same name and area.</body></html>");
            form.add(hint);
            form.add(Box.createVerticalGlue());
            form.revalidate();
            form.repaint();
        }

        private void signIn() {
            String u = userF.getText().trim(), p = new String(passF.getPassword());
            if (mode == 0) {
                if (u.equals(ADMIN_USER) && p.equals(ADMIN_PASS)) {
                    open(null);
                    return;
                }
                fail("Wrong admin username or password");
            } else if (mode == 1) {
                if (u.isEmpty() || p.isEmpty()) {
                    fail("Enter your name and password");
                    return;
                }
                Beneficiary b = sys.authBeneficiary(u, p);
                if (b != null) {
                    open(b);
                    return;
                }
                fail("Name or password is incorrect. New here? Create an account");
            } else {
                String conf = new String(confirmF.getPassword());
                String area = (String) areaBox.getSelectedItem();
                int fam;
                try {
                    fam = Integer.parseInt(famF.getText().trim());
                    if (fam < 1 || fam > 50)
                        throw new NumberFormatException();
                } catch (NumberFormatException ex) {
                    fail("Family members must be a number between 1 and 50");
                    return;
                }
                if (!p.equals(conf)) {
                    fail("Passwords do not match");
                    return;
                }
                String err = sys.createFamilyAccount(u, area, fam, p);
                if (err != null) {
                    fail(err);
                    return;
                }
                open(sys.findBeneficiary(u, area));
            }
        }

        private void fail(String msg) {
            error.setText(msg);
            passF.reset();
            confirmF.reset();
            shake();
        }

        private void shake() {
            Point origin = getLocation();
            int[] dx = { -12, 12, -9, 9, -5, 5, 0 };
            int[] i = { 0 };
            new javax.swing.Timer(30, e -> {
                setLocation(origin.x + dx[i[0]], origin.y);
                if (++i[0] >= dx.length)
                    ((javax.swing.Timer) e.getSource()).stop();
            }).start();
        }

        private void open(Beneficiary b) {
            dispose();
            Runnable back = () -> GuiMain.showLogin(sys);
            if (b == null)
                new GuiMain(sys, back).setVisible(true);
            else
                new BeneficiaryPortal(sys, b, back).setVisible(true);
        }
    }

    // ---------------------------------------------------------------------------------
    // Family portal: the beneficiary logs in, sees the package and signs
    // ---------------------------------------------------------------------------------
    static class PortalHeader extends JPanel {
        double t;
        private final Beneficiary b;

        PortalHeader(Beneficiary b, Runnable logout) {
            super(new BorderLayout());
            this.b = b;
            setPreferredSize(new Dimension(100, 160));
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 28, 30));
            right.setOpaque(false);
            GuiMain.Btn out = new GuiMain.Btn("Log out", Color.WHITE, true);
            out.addActionListener(e -> logout.run());
            right.add(out);
            add(right, BorderLayout.EAST);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = GuiMain.aa(g0);
            int w = getWidth(), h = getHeight();
            g.setPaint(new LinearGradientPaint(0, 0, w, 0, new float[] { 0f, 0.55f, 1f },
                    new Color[] { new Color(0x0F8B8D), new Color(0x2C6FB0), new Color(0x6A4FB6) }));
            g.fillRect(0, 0, w, h);
            g.setPaint(null);
            GuiMain.orb(g, w * 0.25 + 50 * Math.sin(t * 0.5), 20, 200, Color.WHITE, 36);
            paintBubbles(g, w, h, t, 14, 3);
            paintWaves(g, w, h, t, h - 46, 6, new Color(255, 255, 255, 38), new Color(255, 255, 255, 26),
                    new Color(244, 247, 250, 255));
            // avatar with a soft pulsing halo
            double pu = 0.5 + 0.5 * Math.sin(t * 1.4);
            g.setColor(new Color(255, 255, 255, (int) (28 * (1 - pu))));
            g.fill(new Ellipse2D.Double(76 - 50 - 8 * pu, 72 - 50 - 8 * pu, 100 + 16 * pu, 100 + 16 * pu));
            g.setColor(new Color(255, 255, 255, 50));
            g.fillOval(34, 30, 84, 84);
            g.setColor(new Color(255, 255, 255, 170));
            g.setStroke(new BasicStroke(2f));
            g.drawOval(34, 30, 84, 84);
            String init = b.getName().isEmpty() ? "?" : b.getName().substring(0, 1).toUpperCase();
            g.setColor(Color.WHITE);
            g.setFont(new Font(GuiMain.FONT, Font.BOLD, 38));
            g.drawString(init, 76 - g.getFontMetrics().stringWidth(init) / 2, 85);
            g.setFont(new Font(GuiMain.FONT, Font.BOLD, 28));
            g.drawString("Welcome, " + b.getName(), 140, 62);
            g.setColor(new Color(255, 255, 255, 215));
            g.setFont(new Font(GuiMain.FONT, Font.PLAIN, 14));
            g.drawString(b.getLocation() + "   |   family of " + b.getFamilyMembers(), 142, 86);
            // status pill
            boolean got = b.hasReceivedRelief();
            String s = got ? "Relief received" : "Relief pending: please sign below";
            g.setFont(GuiMain.SMALL_BOLD);
            int pw = g.getFontMetrics().stringWidth(s) + 44;
            g.setColor(new Color(255, 255, 255, 235));
            g.fillRoundRect(142, 98, pw, 26, 26, 26);
            Color c = got ? GuiMain.GREEN : GuiMain.ORANGE;
            g.setColor(c);
            g.fillOval(154, 107, 8, 8);
            g.drawString(s, 170, 115);
            g.dispose();
        }
    }

    /** Green circle with a check mark that draws itself. */
    static class CheckBadge extends JComponent {
        private double p;
        private javax.swing.Timer tick;

        CheckBadge() {
            setPreferredSize(new Dimension(120, 120));
        }

        @Override
        public void addNotify() {
            super.addNotify();
            p = 0;
            tick = new javax.swing.Timer(16, e -> {
                p += 0.025;
                if (p >= 1) {
                    p = 1;
                    ((javax.swing.Timer) e.getSource()).stop();
                }
                repaint();
            });
            tick.start();
        }

        @Override
        public void removeNotify() {
            if (tick != null)
                tick.stop();
            super.removeNotify();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = GuiMain.aa(g0);
            double c = easeOutBack(clamp01(p / 0.6)), d = 100 * c, cx = 60, cy = 60;
            g.setColor(GuiMain.alpha(GuiMain.GREEN, 40));
            g.fill(new Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
            g.setColor(GuiMain.GREEN);
            g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
            double q = clamp01((p - 0.5) / 0.5);
            double ax = 36, ay = 62, bx = 53, by = 79, ex = 86, ey = 44;
            if (q > 0) {
                double q1 = Math.min(1, q * 2), q2 = Math.max(0, q * 2 - 1);
                g.draw(new Line2D.Double(ax, ay, ax + (bx - ax) * q1, ay + (by - ay) * q1));
                if (q2 > 0)
                    g.draw(new Line2D.Double(bx, by, bx + (ex - bx) * q2, by + (ey - by) * q2));
            }
            g.dispose();
        }
    }

    /** Shows the saved signature of a family. */
    static class SigView extends JComponent {
        private final Beneficiary b;

        SigView(Beneficiary b) {
            this.b = b;
            setPreferredSize(new Dimension(290, 124));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = GuiMain.aa(g0);
            int w = getWidth(), h = getHeight();
            g.setColor(Color.WHITE);
            g.fillRoundRect(0, 0, w - 1, h - 1, 16, 16);
            g.setColor(new Color(0xCFD7E1));
            g.setStroke(new BasicStroke(1.2f));
            g.drawRoundRect(0, 0, w - 1, h - 1, 16, 16);
            if (!b.getSignature().isEmpty())
                GuiMain.drawSig(g, b.getSignature(), 16, 12, w - 32, h - 40, GuiMain.INK, 2.2f);
            else if (!b.getTypedSign().isEmpty()) {
                g.setColor(GuiMain.INK);
                g.setFont(new Font(Font.SERIF, Font.ITALIC, 24));
                g.drawString(b.getTypedSign(), 20, h / 2);
            }
            g.setColor(GuiMain.MUTED);
            g.setFont(GuiMain.SMALL);
            g.drawString("Your signature", 16, h - 12);
            g.dispose();
        }
    }

    static class BeneficiaryPortal extends JFrame {
        private final ReliefNetworkSystem sys;
        private final Beneficiary b;
        private final JPanel content = new JPanel(new BorderLayout(0, 16));
        private final PortalHeader header;
        private final javax.swing.Timer anim;

        BeneficiaryPortal(ReliefNetworkSystem sys, Beneficiary b, Runnable onLogout) {
            super(APP_NAME + " | Family portal");
            this.sys = sys;
            this.b = b;
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            setSize(1040, 740);
            setMinimumSize(new Dimension(920, 660));
            setLocationRelativeTo(null);
            setContentPane(new GuiMain.BgPanel());
            header = new PortalHeader(b, () -> {
                dispose();
                onLogout.run();
            });
            add(header, BorderLayout.NORTH);
            content.setOpaque(false);
            content.setBorder(new EmptyBorder(14, 28, 24, 28));
            add(content, BorderLayout.CENTER); // FIXED: was "BorderLayout.CadminENTER" (compile error)
            render();
            anim = new javax.swing.Timer(40, e -> {
                header.t += 0.04;
                header.repaint();
            });
            anim.start();
        }

        @Override
        public void dispose() {
            if (anim != null)
                anim.stop();
            super.dispose();
        }

        private JComponent tile(String title, String value, int icon, Color c) {
            JLabel v = new JLabel(value);
            v.setFont(new Font(GuiMain.FONT, Font.BOLD, 24));
            v.setForeground(GuiMain.TEXT);
            return new GuiMain.KpiCard(title, v, icon, c);
        }

        private void render() {
            content.removeAll();
            ReliefPackage pk = new ReliefPackage(b);
            JPanel tiles = new JPanel(new GridLayout(1, 4, 14, 0));
            tiles.setOpaque(false);
            tiles.add(tile("Family members", "" + b.getFamilyMembers(), 3, GuiMain.PURPLE));
            tiles.add(tile("Food packets", "" + pk.food, 2, GuiMain.ORANGE));
            tiles.add(tile("Water bottles", "" + pk.water, 7, GuiMain.BLUE));
            tiles.add(tile("Medicine kits", "" + pk.medicine, 5, GuiMain.GREEN));
            content.add(tiles, BorderLayout.NORTH);
            content.add(b.hasReceivedRelief() ? receivedCard() : signCard(), BorderLayout.CENTER);
            content.revalidate();
            content.repaint();
        }

        private JComponent signCard() {
            GuiMain.Card card = new GuiMain.Card(new BorderLayout(0, 14));
            card.add(GuiMain.heading("Sign to receive your relief",
                    "Draw your signature in the box. After you sign, your relief is marked Received automatically."),
                    BorderLayout.NORTH);
            GuiMain.SignaturePad pad = new GuiMain.SignaturePad();
            JPanel wrap = new JPanel(new GridBagLayout());
            wrap.setOpaque(false);
            wrap.add(pad);
            JLabel msg = new JLabel(" ");
            msg.setFont(GuiMain.SMALL_BOLD);
            msg.setForeground(GuiMain.ORANGE);
            GuiMain.Btn clear = new GuiMain.Btn("Clear", GuiMain.RED, true),
                    go = new GuiMain.Btn("Sign and receive relief", GuiMain.ACCENT);
            clear.addActionListener(e -> {
                pad.clear();
                msg.setText(" ");
            });
            go.addActionListener(e -> {
                if (pad.isEmpty()) {
                    msg.setText("Please sign inside the box first. Without a signature your relief stays Pending.");
                    return;
                }
                String r = sys.signRelief(b.getName(), b.getLocation(), pad.copy(), "");
                if (r.startsWith("Approved"))
                    render();
                else
                    msg.setText(r);
            });
            JPanel bottom = new JPanel(new BorderLayout());
            bottom.setOpaque(false);
            bottom.add(msg, BorderLayout.WEST);
            bottom.add(GuiMain.toolbar(clear, go), BorderLayout.EAST);
            card.add(wrap, BorderLayout.CENTER);
            card.add(bottom, BorderLayout.SOUTH);
            return card;
        }

        private JComponent receivedCard() {
            GuiMain.Card card = new GuiMain.Card(new BorderLayout(0, 14));
            String when = b.getSignedAt() == null ? ""
                    : b.getSignedAt().format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH));
            card.add(GuiMain.heading("Relief received", "Signed on " + when), BorderLayout.NORTH);
            JPanel mid = new JPanel(new FlowLayout(FlowLayout.CENTER, 36, 24));
            mid.setOpaque(false);
            JLabel thanks = new JLabel("<html><div style='width:300px'><b style='font-size:16px'>Thank you, "
                    + GuiMain.html(b.getName())
                    + "</b><br><br><span style='color:#6B7A8C'>Your signature is saved. Your family's relief package is recorded as Received and cannot be requested again.</span></div></html>");
            thanks.setFont(GuiMain.BASE);
            mid.add(new CheckBadge());
            mid.add(thanks);
            mid.add(new SigView(b));
            card.add(mid, BorderLayout.CENTER);
            return card;
        }
    }
}
