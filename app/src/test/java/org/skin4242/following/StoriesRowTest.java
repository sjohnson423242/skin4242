package org.skin4242.following;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StoriesRowTest {

    @Test
    public void readsPositionAndHeight() {
        StoriesRow row = StoriesRow.parse("44,104");
        assertTrue(row.isPresent());
        assertEquals(44, row.top);
        assertEquals(104, row.height);
        assertFalse(row.dialogOpen);
    }

    @Test
    public void recognisesAnOpenDialog() {
        assertTrue(StoriesRow.parse("dialog").dialogOpen);
        assertFalse(StoriesRow.parse("dialog").isPresent());
    }

    @Test
    public void anythingElseMeansNoRow() {
        for (String value : new String[] {null, "", "none", "0", "0,", ",104", "-5,104", "0,9999", "0,171", "0,20",
                "999,104", "0,104,1", " 0,104", "0,1e2", "Dialog", "\u0660,\u0661\u0660\u0664"}) {
            StoriesRow row = StoriesRow.parse(value);
            assertFalse(String.valueOf(value), row.isPresent());
            assertFalse(String.valueOf(value), row.dialogOpen);
        }
    }
}
