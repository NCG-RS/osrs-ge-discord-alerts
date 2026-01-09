package com.ncg.gediscordbot.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "items")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Item {
    @Id
    private Integer id;

    @Column(nullable = false)
    private String itemName;

	@Column(nullable = false)
	private boolean isActive;

}
