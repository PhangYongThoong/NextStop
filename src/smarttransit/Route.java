package smarttransit;

/** Result of a shortest-path search: the stop indexes in order and the total distance. */
public class Route {
    private int[] stopIndexes;
    private double totalKm;

    public Route(int[] stopIndexes, double totalKm) {
        this.stopIndexes = stopIndexes;
        this.totalKm = totalKm;
    }

    public int getLength() { return stopIndexes.length; }
    public int getStopIndex(int i) { return stopIndexes[i]; }
    public double getTotalKm() { return totalKm; }

    /** Number of stops passed on the way (not counting the first and last). */
    public int getStopsPassed() {
        return stopIndexes.length < 2 ? 0 : stopIndexes.length - 2;
    }

    /** Stop names joined with arrows, e.g. "UM Main Gate -> Library -> FSKTM". */
    public String describe(TransitSystem system) {
        String text = "";
        for (int i = 0; i < stopIndexes.length; i++) {
            if (i > 0) text += " -> ";
            text += system.getStop(stopIndexes[i]).getName();
        }
        return text;
    }
}
