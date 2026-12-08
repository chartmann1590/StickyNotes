package com.charles.stickynotes;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.charles.stickynotes.databinding.ActivityMainBinding;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.initialization.InitializationStatus;
import com.google.android.gms.ads.initialization.OnInitializationCompleteListener;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.FormError;
import com.google.android.ump.UserMessagingPlatform;
import com.google.firebase.analytics.FirebaseAnalytics;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private FirebaseAnalytics firebaseAnalytics;
    private AdView bannerView;
    private ConsentInformation consentInformation;
    private final StickyNote note = new StickyNote();
    private int currentNoteIndex = 0;
    private ArrayAdapter<String> noteListAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainContainer, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        firebaseAnalytics = FirebaseAnalytics.getInstance(this);
        setSupportActionBar(binding.toolbar);

        currentNoteIndex = note.getSelectedIndex(this);
        String requestedNoteId = getIntent().getStringExtra(NewAppWidget.EXTRA_NOTE_ID);
        if (!TextUtils.isEmpty(requestedNoteId)) {
            currentNoteIndex = note.getIndexByNoteId(this, requestedNoteId);
            note.setSelectedIndex(this, currentNoteIndex);
        }
        setupNotesList();
        refreshEditorFromSelected();
        startConsentFlow();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        MenuItem privacyOptions = menu.findItem(R.id.action_privacy_options);
        if (privacyOptions != null) {
            privacyOptions.setVisible(consentInformation != null
                    && consentInformation.getPrivacyOptionsRequirementStatus()
                    == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        persistCurrentEditor();
        int id = item.getItemId();
        if (id == R.id.action_share) {
            shareNote();
            return true;
        }
        if (id == R.id.action_new_note) {
            currentNoteIndex = note.addNote(this);
            refreshEditorFromSelected();
            Toast.makeText(this, R.string.toast_note_created, Toast.LENGTH_SHORT).show();
            return true;
        }
        if (id == R.id.action_previous_note) {
            moveToNote(-1);
            return true;
        }
        if (id == R.id.action_next_note) {
            moveToNote(1);
            return true;
        }
        if (id == R.id.action_delete_note) {
            currentNoteIndex = note.deleteCurrentNote(this);
            refreshEditorFromSelected();
            updateWidget();
            Toast.makeText(this, R.string.toast_note_deleted, Toast.LENGTH_SHORT).show();
            return true;
        }
        if (id == R.id.action_clear) {
            binding.noteEditor.setText("");
            persistCurrentEditor();
            updateToolbarSubtitle();
            Toast.makeText(this, R.string.toast_cleared, Toast.LENGTH_SHORT).show();
            return true;
        }
        if (id == R.id.action_privacy) {
            openInCustomTab(BuildConfig.PRIVACY_POLICY_URL);
            return true;
        }
        if (id == R.id.action_privacy_options) {
            UserMessagingPlatform.showPrivacyOptionsForm(this, formError -> invalidateOptionsMenu());
            return true;
        }
        if (id == R.id.action_about) {
            showAbout();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void shareNote() {
        String text = binding.noteEditor.getText() != null ? binding.noteEditor.getText().toString() : "";
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, getString(R.string.menu_share)));
    }

    private void moveToNote(int delta) {
        int count = note.noteCount(this);
        if (count <= 1) {
            updateToolbarSubtitle();
            return;
        }
        int next = (currentNoteIndex + delta + count) % count;
        currentNoteIndex = next;
        note.setSelectedIndex(this, currentNoteIndex);
        refreshEditorFromSelected();
    }

    private void setupNotesList() {
        ListView listView = binding.notesList;
        noteListAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, buildNoteRows());
        listView.setAdapter(noteListAdapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            persistCurrentEditor();
            currentNoteIndex = position;
            note.setSelectedIndex(this, currentNoteIndex);
            refreshEditorFromSelected();
        });
    }

    private java.util.List<String> buildNoteRows() {
        java.util.List<String> notes = note.getNotes(this);
        java.util.List<String> rows = new java.util.ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            String txt = notes.get(i) == null ? "" : notes.get(i).trim();
            if (txt.isEmpty()) {
                txt = "(empty)";
            }
            if (txt.length() > 30) {
                txt = txt.substring(0, 30) + "...";
            }
            rows.add("Note " + (i + 1) + ": " + txt);
        }
        return rows;
    }

    private void refreshNotesList() {
        if (noteListAdapter == null) {
            return;
        }
        noteListAdapter.clear();
        noteListAdapter.addAll(buildNoteRows());
        noteListAdapter.notifyDataSetChanged();
    }

    private void refreshEditorFromSelected() {
        currentNoteIndex = note.getSelectedIndex(this);
        binding.noteEditor.setText(note.getCurrentNote(this));
        updateToolbarSubtitle();
        refreshNotesList();
    }

    private void updateToolbarSubtitle() {
        int count = note.noteCount(this);
        int selected = note.getSelectedIndex(this) + 1;
        binding.toolbar.setSubtitle(getString(R.string.toolbar_note_counter, selected, count));
    }

    private void persistCurrentEditor() {
        TextInputEditText editor = binding.noteEditor;
        String text = editor.getText() != null ? editor.getText().toString() : "";
        note.updateCurrentNote(this, text);
    }

    private void openInCustomTab(String url) {
        if (TextUtils.isEmpty(url)) {
            return;
        }
        CustomTabsIntent intent = new CustomTabsIntent.Builder().build();
        intent.launchUrl(this, Uri.parse(url));
    }

    private void showAbout() {
        String version;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            version = "?";
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_title)
                .setMessage(getString(R.string.about_message, version))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void startConsentFlow() {
        consentInformation = UserMessagingPlatform.getConsentInformation(this);
        ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
        consentInformation.requestConsentInfoUpdate(
                this,
                params,
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(
                        this,
                        this::onConsentFormDismissed
                ),
                requestConsentError -> onConsentFormDismissed(null)
        );
    }

    private void onConsentFormDismissed(@Nullable FormError formError) {
        invalidateOptionsMenu();
        if (consentInformation != null && !consentInformation.canRequestAds()) {
            return;
        }
        MobileAds.initialize(this, new OnInitializationCompleteListener() {
            @Override
            public void onInitializationComplete(@NonNull InitializationStatus initializationStatus) {
                runOnUiThread(MainActivity.this::loadAllAds);
            }
        });
    }

    private void loadAllAds() {
        if (bannerView != null) {
            return;
        }
        bannerView = new AdView(this);
        bannerView.setAdUnitId(BuildConfig.ADMOB_BANNER_AD_UNIT_ID);
        bannerView.setAdSize(AdSize.BANNER);
        binding.adViewContainer.removeAllViews();
        binding.adViewContainer.addView(bannerView);
        bannerView.loadAd(new AdRequest.Builder().build());
    }

    public void updateWidget() {
        NewAppWidget.updateAllWidgets(this);
    }

    public void saveButton(View v) {
        persistCurrentEditor();
        updateWidget();
        refreshNotesList();
        Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        persistCurrentEditor();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (bannerView != null) {
            bannerView.destroy();
            bannerView = null;
        }
        super.onDestroy();
    }
}
