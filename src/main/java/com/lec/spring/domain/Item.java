package com.lec.spring.domain;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.*;

import java.time.LocalDateTime;


@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Item {

    private Long id;
    private String name;
    private String category;
    private String description;

    private Boolean isAvailable;
    private String imageUrl;

    public Boolean getIsAvailable() {
        return isAvailable;
    }
    public void setIsAvailable(Boolean isAvailable) {
        this.isAvailable = isAvailable;
    }

    // - 브랜드가 대여를 멈춘 상태. 반납돼도 이 값이 true면 대여 불가로 남음
    private Boolean isPaused;
    public Boolean getIsPaused() {
        return isPaused;
    }
    public void setIsPaused(Boolean isPaused) {
        this.isPaused = isPaused;
    }
    
    @JsonIgnore
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;

    private StatusItem statusItem;
    public StatusItem getStatusItem() {
        return statusItem;
    }

    public void setStatusItem(StatusItem statusItem) {
        this.statusItem = statusItem;
    }
    public enum StatusItem{A, B, C};

    private Boolean isExist;

    public Boolean getIsExist() {
        return isExist;
    }

    public void setIsExist(Boolean isExist) {
        this.isExist = isExist;
    }

    private Brand brand;

    public Brand getBrand() {
        return brand;
    }

    public void setBrand(Brand brand) {
        this.brand = brand;
    }

    private ItemAttachment attachment;

    public ItemAttachment getAttachment() {
        return attachment;
    }

    public void setAttachment(ItemAttachment attachment) {
        this.attachment = attachment;
    }
}
