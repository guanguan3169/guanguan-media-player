package com.github.tvbox.osc.bean;

import com.thoughtworks.xstream.annotations.XStreamAlias;

import java.io.Serializable;
import java.util.List;

/**
 * @author pj567
 * @date :2020/12/18
 * @description:
 */
@XStreamAlias("rss")
public class AbsSortXml implements Serializable {
    public String sourceKey;

    /** Request/parse failure, distinct from a successful response with no categories. */
    public transient boolean requestFailed;

    /** 真实失败原因，首页错误页直接显示，不许吞。 */
    public transient String errorMessage;

    /** Categories loaded, but the separate home recommendation request failed. */
    public transient boolean recommendFailed;

    @XStreamAlias("class")
    public MovieSort classes;

    @XStreamAlias("list")
    public Movie list;

    public List<Movie.Video> videoList;
}
