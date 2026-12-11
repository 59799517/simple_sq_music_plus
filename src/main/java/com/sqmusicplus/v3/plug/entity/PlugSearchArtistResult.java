package com.sqmusicplus.v3.plug.entity;

import com.alibaba.fastjson2.JSONObject;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * Created with IntelliJ IDEA.
 * User: SQ
 * Date: 2022/11/21
 * Time: 16:51
 * Description: 搜索结果返回对象
 */
@Data
@Accessors(chain = true)
public class PlugSearchArtistResult {

    private String artistName;

    /**
     * 歌手id
     */
    private String artistid;

    /**
     * 搜索类型
     */
    private String plugName;
    /**
     * 歌曲图片（必须是完整的url地址）
     */
    private String pic;
    /**
     * 总个数
     */
    String total;
    /**
     * 其余信息
     */
    private JSONObject dataInfo;


}
