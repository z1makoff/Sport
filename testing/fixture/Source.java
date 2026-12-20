package sport.fixture;

import android.app.Activity;
import android.health.connect.*;
import android.health.connect.datatypes.*;
import android.os.*;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;

/** Independent Health Connect origin for the disposable Android 15 emulator. */
public class Source extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!"ranchu".equals(Build.HARDWARE) && !"goldfish".equals(Build.HARDWARE)) {
            finish();
            return;
        }
        List<android.health.connect.datatypes.Record> rows = new ArrayList<>();
        long now = System.currentTimeMillis();
        long late = getIntent().getLongExtra("late",0L);
        for (int i=0; i<(late==0 ? 2 : 1); i++) {
            Instant start = Instant.ofEpochMilli(late==0 ? now - 7200000L - i*600000L : late);
            Instant end = start.plusSeconds(120);
            rows.add(new ExerciseSessionRecord.Builder(meta("run"+i, now), start, end,
                ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING).setTitle("Fixture").build());
            rows.add(new HeartRateRecord.Builder(meta("pulse"+i, now), start, end,
                List.of(new HeartRateRecord.HeartRateSample(123,start.plusSeconds(10)))).build());
        }
        getSystemService(HealthConnectManager.class).insertRecords(rows, getMainExecutor(),
            new OutcomeReceiver<InsertRecordsResponse, HealthConnectException>() {
                public void onResult(InsertRecordsResponse result) { finish(); }
                public void onError(HealthConnectException error) { throw error; }
            });
    }
    private Metadata meta(String key, long version) {
        return new Metadata.Builder().setRecordingMethod(Metadata.RECORDING_METHOD_MANUAL_ENTRY)
            .setClientRecordId(key).setClientRecordVersion(version).build();
    }
}
