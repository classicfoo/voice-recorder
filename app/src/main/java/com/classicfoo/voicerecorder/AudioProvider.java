package com.classicfoo.voicerecorder;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

public class AudioProvider extends ContentProvider {
    static Uri uri(String id){return Uri.parse("content://com.classicfoo.voicerecorder.files/recording/"+id);}
    private ClipStore.Clip resolve(Uri u)throws FileNotFoundException {
        List<String> p=u.getPathSegments();
        if(!"com.classicfoo.voicerecorder.files".equals(u.getAuthority())||p.size()!=2||!"recording".equals(p.get(0))||!ClipStore.valid(p.get(1)))throw new FileNotFoundException();
        ClipStore.Clip v=ClipStore.read(getContext(),p.get(1));if(v==null)throw new FileNotFoundException();return v;
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri u){try{resolve(u);return "audio/mp4";}catch(Exception e){return null;}}
    @Override public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new FileNotFoundException();ClipStore.Clip v=resolve(u);return ParcelFileDescriptor.open(ClipStore.audio(getContext(),v.id),ParcelFileDescriptor.MODE_READ_ONLY);}
    @Override public Cursor query(Uri u,String[] projection,String a,String[] b,String sort){try{ClipStore.Clip v=resolve(u);String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;MatrixCursor c=new MatrixCursor(cols);Object[] row=new Object[cols.length];for(int i=0;i<cols.length;i++){if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))row[i]=v.title.replaceAll("[\\\\/\\p{Cntrl}]","_")+".m4a";else if(OpenableColumns.SIZE.equals(cols[i]))row[i]=v.bytes;}c.addRow(row);return c;}catch(Exception e){return null;}}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String a,String[] b){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String a,String[] b){throw new UnsupportedOperationException();}
}
