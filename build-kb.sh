#!/bin/bash
# Manual pipeline for Gryboard (HeliBoard fork) - Gradle daemon unusable on VM.
# DEPS LESSON v0.1.4: androidx.collection must be collection-jvm 1.5.0 (compose ui 1.9.5
# needs OrderedScatterSet, absent in 1.4.2). Multiplatform redirect collection->collection-jvm
# was not chased by resolver; audit dex referenced-vs-defined classes before every release.
set -uo pipefail
export JAVA_HOME="$HOME/workspace/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
export TMPDIR="$HOME/workspace/keyboard-project/tmp"; mkdir -p "$TMPDIR"
KB="$HOME/workspace/keyboard-project"
PROJ="$KB/heliboard-fork/app/src/main"
BT="$KB/sdk37/android-37.0"
AJAR="$KB/sdk37/android-36/android.jar"
LIBS="$KB/libs"; W="$KB/work"
KOTLINC="$KB/kotlinc-2.4.0/bin/kotlinc"
STDLIB="$KB/kotlinc-2.4.0/lib/kotlin-stdlib.jar"
rm -rf "$W"; mkdir -p "$W"/{aars,classes,res-compiled,gen,dex,gen-src/helium314/keyboard/latin/databinding}

echo "== 1. extract AARs =="
for f in "$LIBS"/*.aar; do n=$(basename "$f" .aar); mkdir -p "$W/aars/$n"; unzip -q -o "$f" -d "$W/aars/$n"; done
ls "$W/aars" | wc -l; ls "$LIBS"/*.jar 2>/dev/null | wc -l

# duplicate string/autofill in compose-ui vs androidx.autofill: drop ui copy
grep -rl 'name="autofill"' "$W"/aars/ui-android-*/res/ 2>/dev/null | xargs -r sed -i '/name="autofill"/d'
echo "== 2. aapt2 compile (filtered res: English-only, strip locale values) =="
mkdir -p "$W/res-src"
cp -r "$PROJ/res/." "$W/res-src/"
for d in "$W"/res-src/values-*; do
  b=$(basename "$d")
  case "$b" in values-night|values-night-v31|values-v*|values-sw*dp|values-sw*dp-land|values-land|values-port) ;; values-*) rm -rf "$d";; esac
done
"$BT/aapt2" compile --dir "$W/res-src" -o "$W/res-compiled/app.zip" || exit 1
for d in "$W"/aars/*/; do n=$(basename "$d")
  if [ -d "$d/res" ] && [ -n "$(ls -A "$d/res" 2>/dev/null)" ]; then
    "$BT/aapt2" compile --dir "$d/res" -o "$W/res-compiled/$n.zip" 2>"$W/res-$n.err" || echo "WARN res $n"
  fi
done

echo "== 3. aapt2 link =="
PKGS=""
for d in "$W"/aars/*/; do mf="$d/AndroidManifest.xml"; [ -f "$mf" ] || continue
  p=$(grep -o 'package="[^"]*"' "$mf" | head -1 | sed 's/package="//;s/"//')
  [ -n "$p" ] && PKGS="$PKGS:$p"
done
PKGS="${PKGS#:}"; echo "extra packages: $PKGS"
# manifest: inject package attr (namespace in gradle was helium314.keyboard.latin; appId com.grimm.keyboard)
python3 - "$PROJ/AndroidManifest.xml" "$W/AndroidManifest.xml" <<'PY'
import sys,re
t=open(sys.argv[1]).read()
t=re.sub(r'<manifest\b', '<manifest package="com.grimm.keyboard"', t, count=1)
open(sys.argv[2],'w').write(t)
PY
"$BT/aapt2" link --auto-add-overlay -o "$W/base.apk" -I "$AJAR" --manifest "$W/AndroidManifest.xml" \
  --java "$W/gen" --custom-package helium314.keyboard.latin --extra-packages "$PKGS" \
  --min-sdk-version 21 --target-sdk-version 36 --version-code 5 --version-name 0.1.4 \
  --output-text-symbols "$W/symbols.txt" \
  -A "$PROJ/assets" \
  "$W"/res-compiled/*.zip 2>"$W/link.err" || { tail -30 "$W/link.err"; exit 1; }
echo "base.apk $(du -h "$W/base.apk"|cut -f1); R files $(find "$W/gen" -name 'R.java'|wc -l)"

echo "== 3b. hand-written ViewBinding + BuildConfig =="
DB="$W/gen-src/helium314/keyboard/latin/databinding"
cat > "$DB/StripContainerBinding.java" <<'EOF'
package helium314.keyboard.latin.databinding;
import android.view.*;
import android.widget.*;
import helium314.keyboard.latin.R;
import helium314.keyboard.latin.suggestions.SuggestionStripView;
public final class StripContainerBinding {
  public final FrameLayout root; public final LinearLayout clipboardStrip;
  public final HorizontalScrollView clipboardStripScrollView;
  public final LinearLayout emojiTabStrip; public final SuggestionStripView suggestionStripView;
  private StripContainerBinding(FrameLayout r,LinearLayout a,HorizontalScrollView b,LinearLayout c,SuggestionStripView d){root=r;clipboardStrip=a;clipboardStripScrollView=b;emojiTabStrip=c;suggestionStripView=d;}
  public FrameLayout getRoot(){return root;}
  public static StripContainerBinding bind(View v){return new StripContainerBinding((FrameLayout)v,
    (LinearLayout)v.findViewById(R.id.clipboard_strip),(HorizontalScrollView)v.findViewById(R.id.clipboard_strip_scroll_view),
    (LinearLayout)v.findViewById(R.id.emoji_tab_strip),(SuggestionStripView)v.findViewById(R.id.suggestion_strip_view));}
}
EOF
cat > "$DB/MainKeyboardFrameBinding.java" <<'EOF'
package helium314.keyboard.latin.databinding;
import android.view.*;
import android.widget.*;
import helium314.keyboard.keyboard.MainKeyboardView;
import helium314.keyboard.latin.KeyboardWrapperView;
import helium314.keyboard.latin.R;
public final class MainKeyboardFrameBinding {
  public final LinearLayout root; public final ImageView backgroundGatheringIndicator;
  public final ImageButton btnResizeOneHandedMode, btnStopOneHandedMode, btnSwitchOneHandedMode;
  public final ViewStub clipboardHistory, emojiPalettes;
  public final LinearLayout floatHandleContainer; public final MainKeyboardView keyboardView;
  public final KeyboardWrapperView keyboardViewWrapper; public final StripContainerBinding stripContainer;
  private MainKeyboardFrameBinding(LinearLayout r,ImageView a,ImageButton b,ImageButton c,ImageButton d,ViewStub e,ViewStub f,LinearLayout g,MainKeyboardView h,KeyboardWrapperView i,StripContainerBinding j){root=r;backgroundGatheringIndicator=a;btnResizeOneHandedMode=b;btnStopOneHandedMode=c;btnSwitchOneHandedMode=d;clipboardHistory=e;emojiPalettes=f;floatHandleContainer=g;keyboardView=h;keyboardViewWrapper=i;stripContainer=j;}
  public LinearLayout getRoot(){return root;}
  public static MainKeyboardFrameBinding bind(View v){return new MainKeyboardFrameBinding((LinearLayout)v,
    (ImageView)v.findViewById(R.id.backgroundGatheringIndicator),
    (ImageButton)v.findViewById(R.id.btn_resize_one_handed_mode),(ImageButton)v.findViewById(R.id.btn_stop_one_handed_mode),
    (ImageButton)v.findViewById(R.id.btn_switch_one_handed_mode),(ViewStub)v.findViewById(R.id.clipboard_history),
    (ViewStub)v.findViewById(R.id.emoji_palettes),(LinearLayout)v.findViewById(R.id.float_handle_container),
    (MainKeyboardView)v.findViewById(R.id.keyboard_view),(KeyboardWrapperView)v.findViewById(R.id.keyboard_view_wrapper),
    StripContainerBinding.bind(v.findViewById(R.id.strip_container)));}
}
EOF
cat > "$DB/FakeToastBinding.java" <<'EOF'
package helium314.keyboard.latin.databinding;
import android.view.*; import android.widget.TextView;
public final class FakeToastBinding {
  public final TextView root;
  private FakeToastBinding(TextView r){root=r;}
  public TextView getRoot(){return root;}
  public static FakeToastBinding bind(View v){return new FakeToastBinding((TextView)v);}
}
EOF
cat > "$DB/InputViewBinding.java" <<'EOF'
package helium314.keyboard.latin.databinding;
import android.view.*;
import helium314.keyboard.latin.InputView;
import helium314.keyboard.latin.R;
public final class InputViewBinding {
  public final InputView root; public final FakeToastBinding fakeToast;
  public final MainKeyboardFrameBinding mainKeyboardFrame;
  private InputViewBinding(InputView r,FakeToastBinding a,MainKeyboardFrameBinding b){root=r;fakeToast=a;mainKeyboardFrame=b;}
  public InputView getRoot(){return root;}
  public static InputViewBinding inflate(LayoutInflater i){return inflate(i,null,false);}
  public static InputViewBinding inflate(LayoutInflater i,ViewGroup p,boolean attach){
    View v=i.inflate(R.layout.input_view,p,false); if(attach&&p!=null)p.addView(v); return bind(v);}
  public static InputViewBinding bind(View v){return new InputViewBinding((InputView)v,
    FakeToastBinding.bind(v.findViewById(R.id.fakeToast)),
    MainKeyboardFrameBinding.bind(v.findViewById(R.id.main_keyboard_frame)));}
}
EOF
cat > "$DB/ClipboardSuggestionBinding.java" <<'EOF'
package helium314.keyboard.latin.databinding;
import android.view.*; import android.widget.*;
import helium314.keyboard.latin.R;
public final class ClipboardSuggestionBinding {
  public final LinearLayout root; public final ImageView clipboardSuggestionClose;
  public final ImageView clipboardSuggestionImage; public final TextView clipboardSuggestionText;
  private ClipboardSuggestionBinding(LinearLayout r,ImageView a,ImageView b,TextView c){root=r;clipboardSuggestionClose=a;clipboardSuggestionImage=b;clipboardSuggestionText=c;}
  public LinearLayout getRoot(){return root;}
  public static ClipboardSuggestionBinding inflate(LayoutInflater i,ViewGroup p,boolean attach){
    View v=i.inflate(R.layout.clipboard_suggestion,p,false); if(attach&&p!=null)p.addView(v); return bind(v);}
  public static ClipboardSuggestionBinding bind(View v){return new ClipboardSuggestionBinding((LinearLayout)v,
    (ImageView)v.findViewById(R.id.clipboard_suggestion_close),
    (ImageView)v.findViewById(R.id.clipboard_suggestion_image),
    (TextView)v.findViewById(R.id.clipboard_suggestion_text));}
}
EOF
mkdir -p "$W/gen-src/helium314/keyboard/latin"
cat > "$W/gen-src/helium314/keyboard/latin/BuildConfig.java" <<'EOF'
package helium314.keyboard.latin;
public final class BuildConfig {
  public static final boolean DEBUG = true;
  public static final String APPLICATION_ID = "com.grimm.keyboard";
  public static final String BUILD_TYPE = "debugNoMinify";
  public static final int VERSION_CODE = 5;
  public static final String VERSION_NAME = "0.1.4";
}
EOF

echo "== 4. kotlinc =="
CP="$AJAR"
for j in "$W"/aars/*/classes.jar "$W"/aars/*/libs/*.jar "$LIBS"/*.jar; do [ -e "$j" ] && CP="$CP:$j"; done
CP="$CP:$STDLIB"
find "$PROJ/java" \( -name '*.kt' -o -name '*.java' \) > "$W/sources.txt"
find "$W/gen" -name 'R.java' >> "$W/sources.txt"
find "$W/gen-src" -name '*.java' >> "$W/sources.txt"
wc -l "$W/sources.txt"
JAVA_OPTS="-Xmx2560m -XX:+UseSerialGC" "$KOTLINC" -cp "$CP" -d "$W/classes" \
  -jvm-target 17 \
  -Xplugin="$KB/kotlinc-2.4.0/lib/compose-compiler-plugin.jar" \
  -Xplugin="$KB/kotlinc-2.4.0/lib/kotlin-serialization-compiler-plugin.jar" \
  @"$W/sources.txt" > "$W/kotlinc.log" 2>&1
KEXIT=$?; echo "kotlinc exit $KEXIT"; grep -E "error:" "$W/kotlinc.log" | head -40
[ "$KEXIT" = "0" ] || exit 1
echo "classes: $(find "$W/classes" -name '*.class'|wc -l)"

echo "== 5. javac (R + java sources) =="
JCP="$AJAR:$W/classes:$STDLIB"
for j in "$W"/aars/*/classes.jar "$W"/aars/*/libs/*.jar "$LIBS"/*.jar; do [ -e "$j" ] && JCP="$JCP:$j"; done
javac -nowarn -cp "$JCP" -d "$W/classes" \
  $(find "$W/gen" -name 'R.java') $(find "$W/gen-src" -name '*.java') \
  $(find "$PROJ/java" -name '*.java') > "$W/javac.log" 2>&1 || { grep -E "error" "$W/javac.log"|head -30; exit 1; }
echo "javac ok; classes: $(find "$W/classes" -name '*.class'|wc -l)"

echo "== 6. d8 =="
(cd "$W/classes" && jar cf "$W/app-classes.jar" .)
DEXIN="$W/app-classes.jar"
for j in "$W"/aars/*/classes.jar "$W"/aars/*/libs/*.jar "$LIBS"/*.jar; do [ -e "$j" ] && DEXIN="$DEXIN $j"; done
DEXIN="$DEXIN $STDLIB"
java -Xmx2560m -XX:+UseSerialGC -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --min-api 21 --lib "$AJAR" --output "$W/dex" $DEXIN > "$W/d8.log" 2>&1 || { tail -30 "$W/d8.log"; exit 1; }
ls -la "$W/dex"

echo "== 7. package =="
cp "$W/base.apk" "$W/unsigned.apk"
(cd "$W/dex" && zip -q "$W/unsigned.apk" classes*.dex)
# jar/AAR resources d8 does not carry: META-INF/services (coroutines MainDispatcherFactory!)
mkdir -p "$W/jarres/META-INF/services"
for j in "$LIBS"/*.jar "$W"/aars/*/classes.jar; do
  [ -e "$j" ] && (cd "$W/jarres" && unzip -q -o "$j" 'META-INF/services/*' 2>/dev/null)
done
ls "$W/jarres/META-INF/services/"
(cd "$W/jarres" && zip -q -r "$W/unsigned.apk" META-INF)
# library assets + jni
for d in "$W"/aars/*/; do
  if [ -d "$d/assets" ] && [ -n "$(ls -A "$d/assets" 2>/dev/null)" ]; then (cd "$d" && zip -q -r "$W/unsigned.apk" assets); fi
done
rm -rf "$W/nostage"; mkdir -p "$W/nostage/lib/arm64-v8a"
cp "$PROJ/libs/arm64-v8a/libjni_latinime.so" "$W/nostage/lib/arm64-v8a/"
for d in "$W"/aars/*/; do
  if [ -d "$d/jni/arm64-v8a" ]; then cp "$d/jni/arm64-v8a/"*.so "$W/nostage/lib/arm64-v8a/" 2>/dev/null; fi
done
ls "$W/nostage/lib/arm64-v8a/"
(cd "$W/nostage" && zip -q -0 -r "$W/unsigned.apk" lib)
"$BT/zipalign" -f -p 4 "$W/unsigned.apk" "$W/aligned.apk" || exit 1
"$BT/apksigner" sign --ks "$HOME/workspace/myu-build/debug.keystore" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$KB/Gryboard-0.1.4.apk" "$W/aligned.apk" || exit 1
ls -lh "$KB/Gryboard-0.1.4.apk"
"$BT/aapt2" dump badging "$KB/Gryboard-0.1.4.apk" | head -8
"$BT/apksigner" verify "$KB/Gryboard-0.1.4.apk" && echo SIGN-OK
