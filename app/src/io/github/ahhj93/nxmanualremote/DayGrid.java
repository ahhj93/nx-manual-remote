package io.github.ahhj93.nxmanualremote;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Photos in rows of squares, with a title for each day. */
abstract class DayGrid extends BaseAdapter {
    private static final int TITLE = 0, PHOTOS = 1;

    private static final class Row {
        /** null for a row of photos. */
        String title;
        int first, count;
    }

    private final Activity a;
    private final List<Row> rows = new ArrayList<Row>();
    private final DateFormat format = DateFormat.getDateInstance(DateFormat.LONG);
    private int cols = 3;

    DayGrid(Activity a) {
        this.a = a;
    }

    abstract int size();

    /** When it was taken, or null when nobody knows. They come sorted. */
    abstract Date day(int i);

    abstract void bind(Cell cell, int i);

    abstract void touched(int i);

    /** Shown when there is nothing, may be "". */
    abstract String empty();

    static ListView list(Activity a) {
        ListView v = new ListView(a);
        v.setDivider(null);
        v.setSelector(android.R.color.transparent);
        return v;
    }

    /** After the photos changed, or the width of the screen. */
    void rebuild() {
        cols = Math.max(3, Math.round(a.getResources().getConfiguration().screenWidthDp / 120f));
        rows.clear();
        String before = "";
        Row row = null;
        for (int i = 0; i < size(); i++) {
            Date d = day(i);
            String day = d == null ? "" : format.format(d);
            if (!day.equals(before)) {
                before = day;
                Row t = new Row();
                t.title = day;
                rows.add(t);
                row = null;
            }
            if (row == null || row.count == cols) {
                row = new Row();
                row.first = i;
                rows.add(row);
            }
            row.count++;
        }
        if (rows.isEmpty() && empty().length() > 0) {
            Row none = new Row();
            none.title = empty();
            rows.add(none);
        }
        notifyDataSetChanged();
    }

    /** The cells on the screen again, after their marks changed. */
    void refresh(ListView v) {
        for (int i = 0; i < v.getChildCount(); i++) {
            if (v.getChildAt(i).getTag() instanceof Row) {
                fill((LinearLayout) v.getChildAt(i), (Row) v.getChildAt(i).getTag());
            }
        }
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Object getItem(int i) {
        return rows.get(i);
    }

    @Override
    public long getItemId(int i) {
        return i;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int i) {
        return false;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int i) {
        return rows.get(i).title != null ? TITLE : PHOTOS;
    }

    @Override
    public View getView(int i, View old, ViewGroup parent) {
        Row row = rows.get(i);
        if (row.title != null) {
            TextView t = old != null ? (TextView) old : Ui.text(a, "", 14, Ui.GREY, Ui.MEDIUM);
            t.setPadding(px(16), px(16), px(16), px(8));
            t.setText(row.title);
            return t;
        }
        int side = (parent.getWidth() - px(24) - (cols - 1) * px(4)) / cols;
        LinearLayout line = (LinearLayout) old;
        if (line == null || line.getChildCount() != cols || line.getChildAt(0).getLayoutParams().height != side) {
            line = new LinearLayout(a);
            line.setPadding(px(12), 0, px(12), px(4));
            for (int k = 0; k < cols; k++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(side, side);
                lp.rightMargin = k < cols - 1 ? px(4) : 0;
                line.addView(new Cell(a), lp);
            }
        }
        line.setTag(row);
        fill(line, row);
        return line;
    }

    private void fill(LinearLayout line, Row row) {
        for (int k = 0; k < line.getChildCount(); k++) {
            Cell cell = (Cell) line.getChildAt(k);
            boolean on = k < row.count && row.first + k < size();
            cell.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            if (on) {
                final int index = row.first + k;
                bind(cell, index);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (index < size()) {
                            touched(index);
                        }
                    }
                });
            }
        }
    }

    private int px(float dp) {
        return Ui.px(a, dp);
    }
}
