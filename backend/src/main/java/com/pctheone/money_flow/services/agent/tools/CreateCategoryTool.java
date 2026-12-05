package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.CategoryCreationResultDTO;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.services.CategoryService;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

import static com.pctheone.money_flow.services.agent.ToolSchemas.*;

//---- After register_transaction answered CATEGORY_NOT_FOUND and the owner said yes. Idempotent.
@Component
public class CreateCategoryTool implements AgentTool {

    static final int MAX_NAME_LENGTH = 40;

    @Autowired
    CategoryService categoryService;

    @Override
    public String name() {
        return "create_category";
    }

    @Override
    public String description() {
        return "Creates a category. Only call it when the owner explicitly agreed to create it (for example after "
                + "register_transaction returned CATEGORY_NOT_FOUND and you asked). Then register the transaction again.";
    }

    @Override
    public boolean writes() {
        return true;
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of(
                "name", string("Short category name, capitalized, in the owner's language"),
                "type", stringEnum("EXPENSE or INCOME", List.of("EXPENSE", "INCOME"))));
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        String name = text(arguments, "name").orElseThrow(() -> new IllegalArgumentException("name is required"));
        if (name.length() > MAX_NAME_LENGTH)
            throw new IllegalArgumentException("name is too long");
        CategoryTypeEnum type = CategoryTypeEnum.valueOf(text(arguments, "type").orElse("EXPENSE"));
        CategoryCreationResultDTO result = categoryService.addCategory(name, type, context.ownerId());
        return Map.of(
                "status", result.isCreated() ? "CREATED" : "ALREADY_EXISTS",
                "name", result.getCategory().getDescription(),
                "type", result.getCategory().getType().name());
    }
}
