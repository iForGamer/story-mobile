package io.github.iforgamer.novelvoice;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.util.Log;

import org.junit.runner.Description;
import org.junit.runner.JUnitCore;
import org.junit.runner.Request;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

import io.github.iforgamer.novelvoice.audio.EpisodeMakerTest;
import io.github.iforgamer.novelvoice.book.BookFileTest;
import io.github.iforgamer.novelvoice.book.LibraryTest;

/**
 * Runs the tests on a phone or an emulator:
 *
 *   ./gradlew installDebug installDebugAndroidTest
 *   adb shell am instrument -w io.github.iforgamer.novelvoice.test/io.github.iforgamer.novelvoice.TestRunner
 *
 * They empty the app's list of novels, so don't run them on your own phone.
 */
public class TestRunner extends Instrumentation {
    static TestRunner self;
    private String only;
    private boolean prepare;
    boolean sleep;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        self = this;
        only = arguments.getString("only", "");
        sleep = arguments.containsKey("sleep");
        prepare = arguments.containsKey("prepare");
        start();
    }

    @Override public void onStart() {
        if (prepare) { // for phone-tests.sh, which ends the app in the middle of its work
            AppTest.leaveWork();
            finish(Activity.RESULT_OK, new Bundle());
            return;
        }
        StringBuilder text = new StringBuilder("\n");
        JUnitCore junit = new JUnitCore();
        junit.addListener(new RunListener() {
            @Override public void testStarted(Description test) {
                Log.i("NovelVoiceTest", test.getDisplayName());
            }
            @Override public void testFailure(Failure failure) {
                text.append("FAILED ").append(failure.getTestHeader()).append('\n');
                text.append(failure.getTrace(), 0, Math.min(1500, failure.getTrace().length())).append('\n');
            }
        });
        int run = 0, problems = 0;
        for (Class<?> test : new Class<?>[]{BookFileTest.class, LibraryTest.class, EpisodeMakerTest.class,
                AppTest.class}) {
            if (!test.getSimpleName().contains(only) || sleep && test != AppTest.class) continue;
            Result result = sleep ? junit.run(Request.method(test, "worksWhileThePhoneSleeps")) : junit.run(test);
            run += result.getRunCount();
            problems += result.getFailureCount();
            text.append(test.getSimpleName()).append(": ").append(result.getRunCount()).append(" tests, ")
                    .append(result.getFailureCount()).append(" failed\n");
        }
        text.append(problems == 0 ? "ALL PASSED\n" : "PROBLEMS: " + problems + "\n");
        Bundle result = new Bundle();
        result.putString(REPORT_KEY_STREAMRESULT, text + "Total: " + run + "\n");
        finish(Activity.RESULT_OK, result);
    }
}
