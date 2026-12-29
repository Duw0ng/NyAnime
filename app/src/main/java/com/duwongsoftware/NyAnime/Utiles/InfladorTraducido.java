package com.duwongsoftware.NyAnime.Utiles;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatAutoCompleteTextView;
import androidx.appcompat.widget.AppCompatButton;
import androidx.appcompat.widget.AppCompatCheckBox;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.appcompat.widget.AppCompatImageButton;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.appcompat.widget.AppCompatRadioButton;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.appcompat.widget.SearchView;

import com.duwongsoftware.nyanime.idioma.Idioma;
import com.duwongsoftware.nyanime.idioma.IdiomaKt;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.theme.MaterialComponentsViewInflater;

/**
 * Traduce los textos escritos en los layouts, a medida que Android arma cada pantalla. Se activa con el atributo
 * viewInflaterClass de los temas (values/themes.xml). Los textos que se ponen desde el código van con tr().
 */
@Keep
public class InfladorTraducido extends MaterialComponentsViewInflater {

    private static <T extends View> T traducida(T v) {
        if (v == null || !Idioma.INSTANCE.getIngles()) return v;
        CharSequence d = v.getContentDescription();
        if (d != null) v.setContentDescription(IdiomaKt.trFrase(d.toString()));
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getText() != null && t.getText().length() > 0) t.setText(IdiomaKt.trFrase(t.getText().toString()));
            if (t.getHint() != null) t.setHint(IdiomaKt.trFrase(t.getHint().toString()));
        } else if (v instanceof SearchView) {
            SearchView s = (SearchView) v;
            if (s.getQueryHint() != null) s.setQueryHint(IdiomaKt.trFrase(s.getQueryHint().toString()));
        }
        return v;
    }

    @NonNull @Override
    protected AppCompatTextView createTextView(Context context, AttributeSet attrs) { return traducida(super.createTextView(context, attrs)); }

    @NonNull @Override
    protected AppCompatButton createButton(@NonNull Context context, @NonNull AttributeSet attrs) { return traducida(super.createButton(context, attrs)); }

    @NonNull @Override
    protected AppCompatCheckBox createCheckBox(Context context, AttributeSet attrs) { return traducida(super.createCheckBox(context, attrs)); }

    @NonNull @Override
    protected AppCompatRadioButton createRadioButton(Context context, AttributeSet attrs) { return traducida(super.createRadioButton(context, attrs)); }

    @NonNull @Override
    protected AppCompatAutoCompleteTextView createAutoCompleteTextView(@NonNull Context context, AttributeSet attrs) { return traducida(super.createAutoCompleteTextView(context, attrs)); }

    @NonNull @Override
    protected AppCompatEditText createEditText(Context context, AttributeSet attrs) { return traducida(super.createEditText(context, attrs)); }

    @NonNull @Override
    protected AppCompatImageButton createImageButton(Context context, AttributeSet attrs) { return traducida(super.createImageButton(context, attrs)); }

    @NonNull @Override
    protected AppCompatImageView createImageView(Context context, AttributeSet attrs) { return traducida(super.createImageView(context, attrs)); }

    /** Las que en el layout están con el nombre completo. */
    @Override
    protected View createView(Context context, String name, AttributeSet attrs) {
        if (attrs != null && name != null && Idioma.INSTANCE.getIngles()) switch (name) {
            case "androidx.appcompat.widget.AppCompatButton": return traducida(new AppCompatButton(context, attrs));
            case "androidx.appcompat.widget.SearchView": return traducida(new SearchView(context, attrs));
            case "com.google.android.material.button.MaterialButton": return traducida(new MaterialButton(context, attrs));
            case "com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton": return traducida(new ExtendedFloatingActionButton(context, attrs));
        }
        return super.createView(context, name, attrs);
    }
}
